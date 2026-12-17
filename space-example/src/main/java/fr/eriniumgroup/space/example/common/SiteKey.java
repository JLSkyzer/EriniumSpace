package fr.eriniumgroup.space.example.common;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.Optional;
import java.util.UUID;

/**
 * La clé d'un lieu à découvrir : son nom, l'astre autour duquel il tourne et son orbite. Elle dit tout ce qu'il faut
 * pour le placer, client comme serveur ; le serveur vérifie avant de partir qu'il existe bien tel quel.
 *
 * @param name  {@code asteroid:<astre>#<rang>} ou {@code wreck:<événement>}
 * @param around l'astre
 */
public record SiteKey(String name, Id around, OrbitElements orbit) {
    private static final String ASTEROID = "asteroid:";
    private static final String WRECK = "wreck:";

    public static String asteroid(Id body, int index) {
        return ASTEROID + body + "#" + index;
    }

    public static String wreck(UUID event) {
        return WRECK + event;
    }

    public static boolean isWreck(String name) {
        return name.startsWith(WRECK);
    }

    /** Le rang d'un astéroïde nommé ainsi autour de {@code body}. */
    public static Optional<Integer> index(String name, Id body) {
        String prefix = ASTEROID + body + "#";
        if (!name.startsWith(prefix)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Integer.parseInt(name.substring(prefix.length())));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    public Anchor anchor() {
        return new Anchor(Ref.body(around), Motion.kepler(orbit));
    }

    /** La clé écrite, celle d'une destination de type {@link Ids#PLACE}. */
    public String write() {
        return name + "|" + around + "|" + orbit.semiMajorAxis() + "," + orbit.eccentricity() + ","
                + orbit.inclination() + "," + orbit.ascendingNode() + "," + orbit.argumentOfPeriapsis() + ","
                + orbit.meanAnomalyAtEpoch() + "," + orbit.period();
    }

    public static Optional<SiteKey> read(String text) {
        String[] parts = text.split("\\|");
        if (parts.length != 3) {
            return Optional.empty();
        }
        String[] o = parts[2].split(",");
        if (o.length != 7) {
            return Optional.empty();
        }
        try {
            return Optional.of(new SiteKey(parts[0], Id.parse(parts[1]), new OrbitElements(Double.parseDouble(o[0]),
                    Double.parseDouble(o[1]), Double.parseDouble(o[2]), Double.parseDouble(o[3]),
                    Double.parseDouble(o[4]), Double.parseDouble(o[5]), Double.parseDouble(o[6]))));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
