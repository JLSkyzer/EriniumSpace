package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.regions.Region;
import net.minecraftforge.eventbus.api.Cancelable;

/** Une région va être retirée. Arrivée au bout de sa durée, l'annuler est sans effet. */
@Cancelable
public class RegionRemoveEvent extends RegionEvent {

    private final boolean expired;

    /**
     * Construit par le moteur.
     *
     * @param region la région
     * @param expired si sa durée est écoulée
     */
    public RegionRemoveEvent(Region region, boolean expired) {
        super(region);
        this.expired = expired;
    }

    /** {@return si sa durée est écoulée} */
    public boolean expired() {
        return expired;
    }
}
