package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.objects.SpaceObject;
import net.minecraftforge.eventbus.api.Cancelable;

/**
 * Un objet libre va être retiré, si personne ne l'annule. Arrivé au bout de sa durée, l'annuler est sans effet.
 *
 * <p>Il n'est pas encore parti, et un autre mod peut le garder : pour effacer ce qu'on sait de lui, écouter plutôt
 * {@link ObjectRemovedEvent}, qui vient après et dit tous les retraits. Un secteur que le moteur reprend n'est pas annoncé
 * ici, objet par objet, mais par une seule question pour tout le secteur :
 * {@link fr.eriniumgroup.space.api.sectors.SectorReclaimEvent}.
 */
@Cancelable
public class ObjectRemoveEvent extends ObjectEvent {

    private final boolean expired;

    /**
     * Construit par le moteur.
     *
     * @param object l'objet
     * @param expired si sa durée est écoulée
     */
    public ObjectRemoveEvent(SpaceObject object, boolean expired) {
        super(object);
        this.expired = expired;
    }

    /** {@return si sa durée est écoulée} */
    public boolean expired() {
        return expired;
    }
}
