package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import net.minecraftforge.eventbus.api.Cancelable;

/**
 * Une pose ou un déplacement va commencer : tout a été vérifié, rien n'est encore écrit, verrouillé ni tenu. L'annuler fait
 * refuser la demande ({@code SpaceRefusedException}, raison {@code CANCELLED}) ; un écouteur qui lève la fait refuser aussi.
 * Un mod de claims ou de quotas s'y branche.
 */
@Cancelable
public class StructureStartEvent extends StructureEvent {
    /**
     * Construit par le moteur.
     *
     * @param job       le travail, encore à l'état {@code QUEUED}
     * @param kind      ce qu'il fait
     * @param dimension le monde de la cible
     * @param box       la zone qu'il écrit
     */
    public StructureStartEvent(StructureJob<?> job, Kind kind, Id dimension, Box box) {
        super(job, kind, dimension, box);
    }
}
