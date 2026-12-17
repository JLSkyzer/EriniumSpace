package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.regions.Region;
import net.minecraftforge.eventbus.api.Cancelable;

/** Une région va être créée. */
@Cancelable
public class RegionCreateEvent extends RegionEvent {

    /**
     * Construit par le moteur.
     *
     * @param region la région
     */
    public RegionCreateEvent(Region region) {
        super(region);
    }
}
