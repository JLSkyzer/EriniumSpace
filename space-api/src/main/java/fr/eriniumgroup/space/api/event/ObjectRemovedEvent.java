package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.objects.SpaceObject;
import java.util.Objects;

/**
 * A free object is gone, whatever took it away. This is where a mod drops what it keeps about it: the event comes once per
 * object, once the removal is certain. Inside a batch of writes that is after the batch, and never if the batch is given up.
 *
 * <p>It cannot be cancelled. To keep an object, listen before: {@link ObjectRemoveEvent}, or
 * {@link fr.eriniumgroup.space.api.sectors.SectorReclaimEvent} when a whole sector is taken back. A listener may remove
 * and make other objects.
 */
public class ObjectRemovedEvent extends ObjectEvent {

    /** What took it away. */
    public enum Cause {
        /** A mod, a command, or the answer to a collision. */
        REMOVED,
        /** Its lifetime had passed. */
        EXPIRED,
        /** The engine took back the sector it was made for ({@code sectors.reclaimUntouchedHours}). */
        RECLAIMED
    }

    private final Cause cause;

    /**
     * Made by the engine.
     *
     * @param object the object as it was last; the service no longer knows it
     * @param cause  what took it away
     */
    public ObjectRemovedEvent(SpaceObject object, Cause cause) {
        super(object);
        this.cause = Objects.requireNonNull(cause, "cause");
    }

    /** {@return what took it away} */
    public Cause cause() {
        return cause;
    }
}
