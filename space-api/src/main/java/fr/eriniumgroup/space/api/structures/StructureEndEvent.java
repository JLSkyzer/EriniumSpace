package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.Objects;

/**
 * Le travail est fini : réussi ({@code DONE}), échoué ou annulé, et alors défait. La zone est déjà rendue et les chunks
 * relâchés ; {@link StructureJob#result()} est complété. Un écouteur qui lève est journalisé.
 */
public class StructureEndEvent extends StructureEvent {
    private final StructureJob.State state;

    /**
     * Construit par le moteur.
     *
     * @param job       le travail
     * @param kind      ce qu'il fait
     * @param dimension le monde de la cible
     * @param box       la zone qu'il a écrite
     * @param state     l'état final : {@code DONE}, {@code FAILED} ou {@code CANCELLED}
     */
    public StructureEndEvent(StructureJob<?> job, Kind kind, Id dimension, Box box, StructureJob.State state) {
        super(job, kind, dimension, box);
        this.state = Objects.requireNonNull(state, "state");
    }

    /** {@return l'état final du travail} */
    public StructureJob.State state() {
        return state;
    }
}
