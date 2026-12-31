package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.objects.SpaceObject;
import net.minecraftforge.eventbus.api.Cancelable;

/**
 * Un objet libre va être retiré. Arrivé au bout de sa durée, l'annuler est sans effet.
 *
 * <p>Quand le moteur reprend un secteur ({@code sectors.reclaimUntouchedHours}), il l'annonce pour chacun de ses objets
 * avant de retirer le premier : une seule annulation les garde tous.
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
