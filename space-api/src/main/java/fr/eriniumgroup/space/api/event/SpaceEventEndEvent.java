package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;

/** Un événement spatial est terminé. */
public class SpaceEventEndEvent extends SpaceEventLifecycleEvent {

    /**
     * Construit par le moteur.
     *
     * @param spaceEvent l'événement spatial
     */
    public SpaceEventEndEvent(SpaceEvent spaceEvent) {
        super(spaceEvent);
    }
}
