package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import net.minecraftforge.eventbus.api.Cancelable;

/** Un événement spatial va commencer. */
@Cancelable
public class SpaceEventStartEvent extends SpaceEventLifecycleEvent {

    /**
     * Construit par le moteur.
     *
     * @param spaceEvent l'événement spatial
     */
    public SpaceEventStartEvent(SpaceEvent spaceEvent) {
        super(spaceEvent);
    }
}
