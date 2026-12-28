package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Ce qu'un data pack change à un type d'événement déclaré par le code.
 *
 * @param enabled  {@code false} : plus aucun déclenchement spontané ; les demandes d'un mod restent servies
 * @param interval vide : celui du type
 * @param duration vide : celle du type
 * @param catchUp  occurrences reconstituées au retour d'une absence ; vide : le réglage {@code events.catchUp}
 */
public record EventOverride(Id type, boolean enabled, OptionalDouble interval, OptionalDouble duration,
        OptionalInt catchUp) {

    /** Le plus d'occurrences qu'on reconstitue pour un type : au-delà, le démarrage se figerait à les préparer. */
    public static final int MOST_CAUGHT_UP = 10_000;

    public EventOverride(Id type, boolean enabled, OptionalDouble interval, OptionalDouble duration) {
        this(type, enabled, interval, duration, OptionalInt.empty());
    }
}
