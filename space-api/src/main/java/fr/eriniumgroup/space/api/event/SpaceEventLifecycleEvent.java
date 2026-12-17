package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Event;

/** Ce qui arrive à un événement spatial. */
public abstract class SpaceEventLifecycleEvent extends Event {

    private final SpaceEvent spaceEvent;

    /**
     * Construit par le moteur.
     *
     * @param spaceEvent l'événement spatial
     */
    protected SpaceEventLifecycleEvent(SpaceEvent spaceEvent) {
        this.spaceEvent = Objects.requireNonNull(spaceEvent, "spaceEvent");
    }

    /** {@return l'événement spatial} */
    public SpaceEvent spaceEvent() {
        return spaceEvent;
    }
}
