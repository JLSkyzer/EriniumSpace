package fr.eriniumgroup.space.api.meteors;

import java.util.Objects;
import java.util.Optional;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Une météorite touche le sol, avant que rien ne soit écrit. L'annuler la fait disparaître sans toucher au monde
 * ({@link Meteor.State#CANCELLED}) ; un écouteur qui lève aussi. {@link #setCrater} remplace le cratère ou l'ôte.
 */
@Cancelable
public class MeteorImpactEvent extends Event {
    private final MeteorImpact impact;
    private Optional<MeteorCrater> crater;
    private final int refusedCells;

    /**
     * Construit par le moteur.
     *
     * @param impact       le choc
     * @param crater       le cratère proposé
     * @param refusedCells combien de ses places la protection refuse
     */
    public MeteorImpactEvent(MeteorImpact impact, Optional<MeteorCrater> crater, int refusedCells) {
        this.impact = Objects.requireNonNull(impact, "impact");
        this.crater = Objects.requireNonNull(crater, "crater");
        this.refusedCells = refusedCells;
    }

    /** {@return le choc} */
    public MeteorImpact impact() {
        return impact;
    }

    /** {@return le cratère qui sera posé} */
    public Optional<MeteorCrater> crater() {
        return crater;
    }

    /**
     * Pose ce cratère au lieu de celui de la loi. La protection s'y applique de même, selon
     * {@link MeteorCrater#ignores}.
     *
     * @param value le cratère ; vide pour aucun
     */
    public void setCrater(Optional<MeteorCrater> value) {
        this.crater = Objects.requireNonNull(value, "crater");
    }

    /**
     * {@return combien de places du cratère <b>proposé par la loi</b> la protection refuse : une région qui interdit
     * l'explosion, un bloc incassable ou un bloc à données}
     */
    public int refusedCells() {
        return refusedCells;
    }
}
