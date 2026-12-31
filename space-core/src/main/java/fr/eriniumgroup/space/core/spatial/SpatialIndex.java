package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Finds the things near a place without going through all of them. The engine has two ({@link SpatialIndexFactory}); a
 * mod may write another one, and this page is the whole contract.
 *
 * <p><strong>Where a thing is.</strong> Each thing is put as a ball: a place next to a <em>frame</em> (a star, a
 * vessel, the origin of a system), and a radius. Its centre at any moment is the position of the frame at that moment
 * plus {@link Entry#local}. The pose of a frame is not stored: it is asked during each search through {@link Frames},
 * so a frame that moves carries its things along without anything being written.
 *
 * <p><strong>What a search gives.</strong> <em>At least</em> every thing of the system whose ball touches what is
 * searched, a distance equal to the sum of the radii included, each one once, in any order. Giving some that do not
 * touch is allowed, since the caller checks their real shape; forgetting one never is, not even by rounding: an index
 * widens its own boxes by a few units in the last place. A thing whose frame has no pose now, or is in another system,
 * is not there.
 *
 * <p><strong>Frames that are things.</strong> A frame may itself be in the index, carried by another frame, and so on
 * to any depth. As long as its entry stands, the position {@link Frames#pose} gives for it stays inside the ball of
 * that entry: whoever lets a thing leave its ball puts it again. An index may rely on this to skip, with a frame that
 * is too far, all that it carries. A frame that is not in the index may be anywhere, and is asked at each search. When
 * a frame has no pose, nothing it carries has one, through any number of frames. A thing carried by itself, directly or
 * through others, has no place: it may be left out, but putting it is not an error and no search may hang on it.
 *
 * <p><strong>Without end.</strong> A radius may be infinite, in an entry as in a search, and a motion of any length:
 * the answer comes at once, never by walking through empty space.
 *
 * <p><strong>Thread.</strong> One thread at a time. {@code frames} and {@code found} never write to the index they are
 * called by.
 */
public interface SpatialIndex {

    /**
     * Puts a thing, or puts it elsewhere if it is already here.
     *
     * @param entry the thing and its ball
     */
    void put(Entry entry);

    /**
     * Takes a thing out. What it carries stays.
     *
     * @param ref the thing
     * @return false if it was not here
     */
    boolean remove(Ref ref);

    /** Takes everything out. */
    void clear();

    /** {@return how many things are here} For whoever checks an index: the engine counts by itself. */
    int size();

    /**
     * Finds what touches a ball.
     *
     * @param centre its centre; only the things of this system are searched
     * @param radius its radius in metres, zero for a point, infinite for the whole system
     * @param frames the pose of the frames, now
     * @param found  receives each thing once
     * @throws IllegalArgumentException if the radius is negative or not a number
     */
    void near(SpacePos centre, double radius, Frames frames, Consumer<Ref> found);

    /**
     * Finds what touches a ball that goes in a straight line, both ends included.
     *
     * @param from   the centre of the ball when it starts; only the things of this system are searched
     * @param motion the whole way it goes, in metres, in the axes of the system; an infinite component goes on that way
     *               for ever, and the finite ones no longer count
     * @param radius its radius in metres, zero for a ray, infinite for the whole system
     * @param frames the pose of the frames, now
     * @param found  receives each thing once
     * @throws IllegalArgumentException if the radius is negative, or if a value is not a number
     */
    void along(SpacePos from, Vec3d motion, double radius, Frames frames, Consumer<Ref> found);

    /**
     * A thing and the ball that holds it, until it is put again. The margin for what the thing may move by then is part
     * of the radius.
     *
     * @param ref    the thing
     * @param frame  what carries it
     * @param local  from the position of the frame to the centre of the ball, in metres, <strong>in the axes of the
     *               system</strong>: they do not turn with the frame
     * @param radius the radius of the ball in metres, zero for a point, infinite for what is everywhere in its system
     */
    record Entry(Ref ref, Ref frame, Vec3d local, double radius) {

        /**
         * Checks the values.
         *
         * @param ref    the thing
         * @param frame  what carries it
         * @param local  from the position of the frame to the centre of the ball, in the axes of the system
         * @param radius the radius of the ball in metres
         * @throws IllegalArgumentException if the place is not finite, or if the radius is negative or not a number
         */
        public Entry {
            Objects.requireNonNull(ref, "ref");
            Objects.requireNonNull(frame, "frame");
            if (!local.isFinite()) {
                throw new IllegalArgumentException("the place of " + ref + " must be finite: " + local);
            }
            if (!(radius >= 0)) {
                throw new IllegalArgumentException("the radius of " + ref + " must be zero or more: " + radius);
            }
        }
    }

    /** Where the frames are during one search. */
    interface Frames {

        /**
         * {@return the pose of this frame now, empty if it has none} Asked at most once per frame and per search. Only
         * the position counts here.
         *
         * @param frame the frame, a star, a system or any thing that carries others
         */
        Optional<Pose> pose(Ref frame);
    }
}
