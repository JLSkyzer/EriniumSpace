package fr.eriniumgroup.space.api.meteors;

import java.util.Objects;
import net.minecraftforge.eventbus.api.Event;

/**
 * Le cratère d'une météorite ne peut pas être posé : il commence à attendre, attend pour un autre motif, ou est
 * abandonné. Une fois par motif, pas à chaque nouvel essai. Posté sur le bus de Forge depuis le fil du serveur ; non
 * annulable : {@link Meteor#cancel} renonce au cratère. Un écouteur qui lève est journalisé.
 */
public class MeteorCraterEvent extends Event {
    private final Meteor meteor;
    private final CraterProblem problem;

    /**
     * Construit par le moteur.
     *
     * @param meteor  la météorite
     * @param problem ce qui empêche son cratère
     */
    public MeteorCraterEvent(Meteor meteor, CraterProblem problem) {
        this.meteor = Objects.requireNonNull(meteor, "meteor");
        this.problem = Objects.requireNonNull(problem, "problem");
    }

    /** {@return la météorite} */
    public Meteor meteor() {
        return meteor;
    }

    /** {@return ce qui empêche son cratère} */
    public CraterProblem problem() {
        return problem;
    }
}
