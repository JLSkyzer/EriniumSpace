package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import net.minecraftforge.eventbus.api.Cancelable;

/**
 * Le travail a avancé d'une tranche (au plus un par tick et par travail), tant qu'il écrit. <b>L'annuler défait le
 * travail</b> : tout ce qui a été écrit est remis comme avant, et le travail finit à l'état {@code FAILED}, avec pour
 * {@link StructureJob#failure()} le refus de l'écouteur. Un écouteur qui lève fait de même. L'événement suit chaque tranche
 * écrite, <b>la dernière comprise</b> : l'annuler à ce moment défait encore tout, le travail n'étant fini qu'au tick suivant.
 * Aucun événement une fois la fin décidée, ni pendant le retour arrière.
 */
@Cancelable
public class StructureProgressEvent extends StructureEvent {
    private final double progress;

    /**
     * Construit par le moteur.
     *
     * @param job       le travail
     * @param kind      ce qu'il fait
     * @param dimension le monde de la cible
     * @param box       la zone qu'il écrit
     * @param progress  l'avancement, de 0 à 1
     */
    public StructureProgressEvent(StructureJob<?> job, Kind kind, Id dimension, Box box, double progress) {
        super(job, kind, dimension, box);
        this.progress = progress;
    }

    /** {@return l'avancement, de 0 à 1} */
    public double progress() {
        return progress;
    }
}
