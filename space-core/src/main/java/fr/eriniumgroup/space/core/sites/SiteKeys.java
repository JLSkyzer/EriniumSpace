package fr.eriniumgroup.space.core.sites;

import fr.eriniumgroup.space.core.asteroids.AsteroidField;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.events.BuiltinEvents;
import fr.eriniumgroup.space.core.events.EventManager;
import fr.eriniumgroup.space.core.events.SpaceEvent;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Ce que désigne la clé d'un lieu, qu'on y soit déjà allé ou non. */
public final class SiteKeys {
    private static final String ASTEROID = "asteroid:";
    private static final String WRECK = "wreck:";

    private SiteKeys() {
    }

    /** Un astéroïde précis d'un champ. */
    public record AsteroidRef(AsteroidField field, int index) {
    }

    public static String wreck(UUID event) {
        return WRECK + event;
    }

    public static boolean isWreck(String key) {
        return key.startsWith(WRECK);
    }

    public static Optional<AsteroidRef> asteroid(String key, List<AsteroidField> fields) {
        int hash = key.lastIndexOf('#');
        if (!key.startsWith(ASTEROID) || hash < 0) {
            return Optional.empty();
        }
        String id = key.substring(ASTEROID.length(), hash);
        try {
            int index = Integer.parseInt(key.substring(hash + 1));
            return fields.stream().filter(f -> f.id().toString().equals(id) && index >= 0 && index < f.count())
                    .findFirst().map(field -> new AsteroidRef(field, index));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * L'orbite d'un lieu : celle gardée à sa première visite, sinon celle que donne sa définition ou son événement
     * encore en cours.
     */
    public static Optional<Anchor> anchor(String key, Function<String, Optional<Site>> sites,
            List<AsteroidField> fields,
            EventManager events, double now) {
        Optional<Anchor> visited = sites.apply(key).map(Site::anchor);
        if (visited.isPresent()) {
            return visited;
        }
        if (key.startsWith(WRECK)) {
            return events.active(now).stream()
                    .filter(e -> e.type().equals(BuiltinEvents.WRECK) && key.equals(wreck(e.id())))
                    .findFirst().map(SpaceEvent::anchor);
        }
        return asteroid(key, fields).map(ref -> ref.field().asteroid(ref.index()).anchor());
    }
}
