package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Event;

/** Deux choses entrent à portée l'une de l'autre, ou en sortent. */
public class ProximityEvent extends Event {
    private final Ref first;
    private final Ref second;
    private final double distance;
    private final boolean entering;

    /**
     * Construit par le moteur.
     *
     * @param first    une chose
     * @param second   l'autre
     * @param distance leur distance en mètres
     * @param entering vrai à l'entrée, faux à la sortie
     */
    public ProximityEvent(Ref first, Ref second, double distance, boolean entering) {
        this.first = Objects.requireNonNull(first, "first");
        this.second = Objects.requireNonNull(second, "second");
        this.distance = distance;
        this.entering = entering;
    }

    /** {@return une chose} */
    public Ref first() {
        return first;
    }

    /** {@return l'autre} */
    public Ref second() {
        return second;
    }

    /** {@return leur distance en mètres} */
    public double distance() {
        return distance;
    }

    /** {@return vrai à l'entrée, faux à la sortie} */
    public boolean entering() {
        return entering;
    }
}
