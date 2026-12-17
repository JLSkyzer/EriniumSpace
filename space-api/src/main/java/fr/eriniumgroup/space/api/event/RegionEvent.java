package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.regions.Region;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Event;

/** Ce qui arrive à une région. */
public abstract class RegionEvent extends Event {

    private final Region region;

    /**
     * Construit par le moteur.
     *
     * @param region la région
     */
    protected RegionEvent(Region region) {
        this.region = Objects.requireNonNull(region, "region");
    }

    /** {@return la région} */
    public Region region() {
        return region;
    }
}
