package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import java.util.Optional;
import java.util.Random;

/** Un type d'événement, le point d'extension des autres mods. */
public interface EventType {

    Id id();

    /** Temps d'univers entre deux occurrences. */
    double interval();

    double duration();

    /**
     * Où a lieu l'occurrence. Une valeur vide signifie tout le système. Le hasard fourni ne dépend que du monde, du
     * type et du rang de l'occurrence : le rattrapage hors ligne donne le même résultat qu'en direct.
     */
    default Optional<Anchor> place(Universe universe, Random random) {
        return Optional.empty();
    }
}
