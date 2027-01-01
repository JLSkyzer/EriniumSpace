package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import java.util.OptionalDouble;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Two things of space meet. Sent only for the things whose {@code PhysicalProfile} says what they meet ({@code hits}):
 * nothing meets anything until a mod says so.
 *
 * <p><b>By itself it changes nothing.</b> The two things go through each other unless a listener acts, or a
 * {@code CollisionRule} answers. Cancelling it asks no rule: nothing at all follows. A meeting of {@link Source#AXION}
 * has already happened when this is sent, since the two craft are solid: cancelling it only stops what would follow.
 *
 * <p><b>It is told once.</b> The same two things meet again only after they have been apart. What is made, put or
 * teleported against something has not met it: nothing is sent.
 *
 * <p>A listener may do anything to the two things, remove them included. If it moves or removes one of them, no rule is
 * asked, and what that thing would have met later on its way is forgotten.
 */
@Cancelable
public class CollisionEvent extends Event {

    /** Who saw the two things meet. */
    public enum Source {
        /** Erinium Space, from the paths of the two things. */
        ENGINE,
        /** The physics of AxionEngine: two craft embodied at the same place of the same world. */
        AXION
    }

    private final Ref first;
    private final Ref second;
    private final double time;
    private final SpacePos position;
    private final Vec3d normal;
    private final Vec3d relativeVelocity;
    private final double speed;
    private final OptionalDouble energy;
    private final Source source;
    private final boolean coarse;
    private final boolean late;

    /**
     * Made by the engine.
     *
     * @param first            one thing
     * @param second           the other
     * @param time             when, in seconds of universe time
     * @param position         where they touch
     * @param normal           of length one, from the second to the first
     * @param relativeVelocity the velocity of the first seen from the second
     * @param speed            how fast they meet
     * @param energy           the energy of the meeting in joules, empty when a mass is not known
     * @param source           who saw it
     * @param coarse           true when it is only known roughly
     * @param late             true when one of the two has changed its way since
     */
    public CollisionEvent(Ref first, Ref second, double time, SpacePos position, Vec3d normal, Vec3d relativeVelocity,
            double speed, OptionalDouble energy, Source source, boolean coarse, boolean late) {
        this.first = Objects.requireNonNull(first, "first");
        this.second = Objects.requireNonNull(second, "second");
        this.time = time;
        this.position = Objects.requireNonNull(position, "position");
        this.normal = Objects.requireNonNull(normal, "normal");
        this.relativeVelocity = Objects.requireNonNull(relativeVelocity, "relativeVelocity");
        this.speed = speed;
        this.energy = Objects.requireNonNull(energy, "energy");
        this.source = Objects.requireNonNull(source, "source");
        this.coarse = coarse;
        this.late = late;
    }

    /** {@return one thing; which of the two is the first says nothing} */
    public Ref first() {
        return first;
    }

    /** {@return the other thing} */
    public Ref second() {
        return second;
    }

    /**
     * {@return true if this thing is one of the two}
     *
     * @param ref the thing
     */
    public boolean involves(Ref ref) {
        return first.equals(ref) || second.equals(ref);
    }

    /**
     * {@return the one of the two that is not this one}
     *
     * @param ref one of the two
     * @throws IllegalArgumentException if it is neither
     */
    public Ref other(Ref ref) {
        if (first.equals(ref)) {
            return second;
        }
        if (second.equals(ref)) {
            return first;
        }
        throw new IllegalArgumentException(ref + " is not in this meeting of " + first + " and " + second);
    }

    /**
     * {@return when they met, in seconds of universe time} Up to one step before now: the engine looks at each tick near
     * players and every {@code collisions.idleTicks} elsewhere, later if there is too much to do, and always tells the
     * real moment.
     */
    public double time() {
        return time;
    }

    /** {@return where they touched, at that moment} */
    public SpacePos position() {
        return position;
    }

    /** {@return the direction of the surfaces where they touched: of length one, from the second to the first} */
    public Vec3d normal() {
        return normal;
    }

    /**
     * {@return the velocity of the first seen from the second at that moment, in the axes of the system} In metres per
     * second of universe time. It counts how each of them turns only when its law of motion says so. For
     * {@link Source#AXION}, only the part along the normal is known, in real seconds.
     */
    public Vec3d relativeVelocity() {
        return relativeVelocity;
    }

    /**
     * {@return how fast they met: the length of the relative velocity, in metres per second of universe time} For
     * {@link Source#AXION}, the speed of approach at the point of contact, in metres per real second.
     */
    public double speed() {
        return speed;
    }

    /**
     * {@return the energy of the meeting, in joules: {@code ½ μ v²}} Empty when the mass of one of them is not known. A
     * body, a region and a zone count as too heavy to move: the mass of the other one is then enough.
     */
    public OptionalDouble energy() {
        return energy;
    }

    /** {@return who saw them meet} */
    public Source source() {
        return source;
    }

    /**
     * {@return true when the moment and the place are only known roughly} Too much time went by at once to be cut as
     * finely as {@code collisions.maxStepSeconds} asks, or the search for the exact contact did not end: they met then or
     * later, and may have missed each other by little. Also true of the last meeting of two things that would touch more than
     * sixteen times in one step: what follows in that step is not looked at.
     */
    public boolean coarse() {
        return coarse;
    }

    /**
     * {@return true when one of the two, or what carries it, has changed its way since they met} Nobody could see them, and
     * the engine looked later: in between a mod has moved one, given it a velocity or attached it, or another meeting has
     * made it bounce. A vessel that flies, or that its mod drives along, is still on its way until an answer or
     * {@code SpatialService.setVelocity} gives its body a velocity. One that you give to the body itself, or through
     * AxionEngine, is not seen here. A touch that AxionEngine sees is told one tick after: for a vessel that is given a
     * velocity by {@code setVelocity} at every tick, it is always late. The engine only knows the tick of such a velocity:
     * given in the very tick of a meeting, it may be missed here, and a touch AxionEngine sees just after it may be told
     * as late.
     *
     * <p>Two meetings of a thing at the same moment are both answered, if they are told in the same tick. Told later, because
     * two others watched for it and did not look at the same tick, the second one is late.
     *
     * <p>The answer of a {@code CollisionRule} then leaves its way alone, so as not to undo that; what it says of the other
     * one is done, except a bounce, which needs both. Removing still happens. A listener or a rule remains free to act by
     * itself, from where the things are now.
     *
     * <p>With {@code collisions.idleTicks} at 0 or 1, it hardly happens, unless the engine has too much to do or a vessel
     * in flight meets several things in one tick.
     */
    public boolean late() {
        return late;
    }
}
