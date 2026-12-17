package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.events.BuiltinEvents;
import fr.eriniumgroup.space.core.events.EventType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Point d'extension des autres mods : enregistrer un type d'événement pendant leur chargement. Le texte annoncé
 * aux joueurs est la clé de traduction {@code event.<namespace>.<chemin>}, avec le nom de l'astre en argument.
 */
public final class SpaceEventTypes {
    private static final Map<Id, EventType> TYPES = new LinkedHashMap<>();

    static {
        BuiltinEvents.all().forEach(SpaceEventTypes::register);
    }

    private SpaceEventTypes() {
    }

    public static synchronized void register(EventType type) {
        if (TYPES.putIfAbsent(type.id(), type) != null) {
            throw new IllegalArgumentException("event type already registered: " + type.id());
        }
    }

    public static synchronized List<EventType> all() {
        return List.copyOf(TYPES.values());
    }
}
