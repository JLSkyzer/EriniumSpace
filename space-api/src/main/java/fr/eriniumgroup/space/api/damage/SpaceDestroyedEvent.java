package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraftforge.eventbus.api.Event;

/**
 * A destruction is done: who did it, to what, and what is left. {@link SpaceDestructionEvent} asks, before anything is done,
 * and can be cancelled; this one tells, and cannot. It follows each destruction that went through, and no other: not one a
 * mod cancelled, nor one that was given up half way.
 *
 * <p>Sent for {@code KEEP} too, as the question is: {@link #destruction()} says what became of the thing. Inside a batch of
 * writes, it comes once the batch is done, and never if it is given up.
 *
 * <p>A listener may destroy other things, which spread in turn: their events come one after the other, never inside this one,
 * so that a chain of any length goes to its end, within {@code damage.maxChain}.
 */
public class SpaceDestroyedEvent extends Event {
    private final DestructionContext hit;
    private final Destruction destruction;
    private final Pose pose;
    private final List<UUID> debris;

    /**
     * Made by the engine.
     *
     * @param hit         the thing and the hit
     * @param destruction what was decided
     * @param pose        where the thing was, {@code null} if it had no place
     * @param debris      the objects it left
     */
    public SpaceDestroyedEvent(DestructionContext hit, Destruction destruction, Pose pose, List<UUID> debris) {
        this.hit = Objects.requireNonNull(hit, "hit");
        this.destruction = Objects.requireNonNull(destruction, "destruction");
        this.pose = pose;
        this.debris = List.copyOf(debris);
    }

    /** {@return what was destroyed; once removed, it no longer exists} */
    public Ref target() {
        return hit.target();
    }

    /** {@return the thing and the hit that ended it, its source included} */
    public DestructionContext hit() {
        return hit;
    }

    /** {@return what became of it, and the debris that were asked for} */
    public Destruction destruction() {
        return destruction;
    }

    /** {@return where it was and how it moved when it was destroyed, empty if it had no place} */
    public Optional<Pose> pose() {
        return Optional.ofNullable(pose);
    }

    /**
     * {@return the debris that were really made, by the identifier of their object} Fewer than asked if a mod refused one,
     * if its type is unknown or fails, or beyond {@code damage.maxDebris}.
     */
    public List<UUID> debris() {
        return debris;
    }
}
