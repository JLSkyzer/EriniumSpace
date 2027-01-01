package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * A thing is about to be destroyed, with what is decided for it: nothing is done yet. Sent for {@code KEEP} too, for a thing
 * whose vital components are all at zero or that leaves debris: it is then the only thing that says it.
 *
 * <p>Cancelling it leaves the thing where it is, its components as the hit left them: the question comes back at its next
 * hit, not before. The thing can no longer be hit while this is sent. Giving it points back here does not save it: what is
 * decided is done all the same, unless this is cancelled.
 *
 * <p>To know that a thing was destroyed, listen to {@link SpaceDestroyedEvent}, sent once it is done: this one may still be
 * cancelled by another listener, or the destruction given up. What becomes of each kind of thing has its own events too:
 * {@code ObjectRemovedEvent}, {@code VesselBodyLostEvent}.
 */
@Cancelable
public class SpaceDestructionEvent extends Event {
    private final DestructionContext hit;
    private final Destruction destruction;

    /**
     * Made by the engine.
     *
     * @param hit         the thing and the hit
     * @param destruction what is decided
     */
    public SpaceDestructionEvent(DestructionContext hit, Destruction destruction) {
        this.hit = Objects.requireNonNull(hit, "hit");
        this.destruction = Objects.requireNonNull(destruction, "destruction");
    }

    /** {@return what is destroyed} */
    public Ref target() {
        return hit.target();
    }

    /** {@return the thing and the hit} */
    public DestructionContext hit() {
        return hit;
    }

    /** {@return what becomes of it and what it leaves} */
    public Destruction destruction() {
        return destruction;
    }
}
