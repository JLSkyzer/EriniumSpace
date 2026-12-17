package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/** Deux choses vont se heurter. L'annuler les laisse se traverser. */
@Cancelable
public class CollisionEvent extends Event {
    private final Ref first;
    private final Ref second;
    private final double speed;

    /**
     * Construit par le moteur.
     *
     * @param first  une chose
     * @param second l'autre
     * @param speed  leur vitesse relative en mètres par seconde d'univers
     */
    public CollisionEvent(Ref first, Ref second, double speed) {
        this.first = Objects.requireNonNull(first, "first");
        this.second = Objects.requireNonNull(second, "second");
        this.speed = speed;
    }

    /** {@return une chose} */
    public Ref first() {
        return first;
    }

    /** {@return l'autre} */
    public Ref second() {
        return second;
    }

    /** {@return leur vitesse relative en mètres par seconde d'univers} */
    public double speed() {
        return speed;
    }
}
