package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.spaceevents.EndReason;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import java.util.Objects;

/** Un événement spatial est terminé. */
public class SpaceEventEndEvent extends SpaceEventLifecycleEvent {

    private final EndReason reason;

    /**
     * Construit par le moteur.
     *
     * @param spaceEvent l'événement spatial
     * @param reason     pourquoi il s'est terminé
     */
    public SpaceEventEndEvent(SpaceEvent spaceEvent, EndReason reason) {
        super(spaceEvent);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /** {@return pourquoi il s'est terminé} */
    public EndReason reason() {
        return reason;
    }
}
