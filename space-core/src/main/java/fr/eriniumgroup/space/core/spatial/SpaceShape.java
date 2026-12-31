package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.List;
import java.util.Objects;

/**
 * The shape of a thing in space, made of convex parts. {@link SpaceShapes} gives the usual ones. A mod makes any other
 * by writing {@link Convex#support}: one method is enough for whatever is convex (an ellipsoid, a cone, a lens), and
 * what is not convex is several parts together.
 *
 * <p>Lengths are metres, measured from the position of the thing, in its own axes (see
 * {@link fr.eriniumgroup.space.core.coordinates.Pose}: its front is {@code -Z}). A shape never changes; a thing that
 * changes shape gets another one. It may be read from several threads at once.
 *
 * <p>A shape that breaks what is asked here (no part, a radius that is not a number, a support point that is not
 * finite) is refused with an {@link IllegalArgumentException} by whatever uses it.
 */
public interface SpaceShape {

    /**
     * {@return the radius in metres of a ball centred on the position of the thing that holds the whole shape, zero for
     * a point, infinite for a shape without end} Too large only costs time. Too small makes contacts be missed.
     */
    double radius();

    /** {@return the convex parts, at least one; they may overlap} */
    List<Part> parts();

    /**
     * One convex part, and where it sits in the shape.
     *
     * @param offset from the position of the thing to the origin of the part, in metres, in the axes of the thing
     * @param turn   from the axes of the part to those of the thing
     * @param convex the part, in its own axes
     */
    record Part(Vec3d offset, Quat turn, Convex convex) {

        /**
         * Checks the values.
         *
         * @param offset from the position of the thing to the origin of the part, in metres, in the axes of the thing
         * @param turn   from the axes of the part to those of the thing
         * @param convex the part, in its own axes
         * @throws IllegalArgumentException if the offset is not finite, or further than a double can square twice
         *                                  ({@link SpaceShapes#FARTHEST})
         */
        public Part {
            Vectors.require(offset, "the offset of a part");
            Objects.requireNonNull(turn, "turn");
            Objects.requireNonNull(convex, "convex");
        }
    }

    /**
     * A convex solid, told by its furthest points: a core, grown by a margin all around. A ball is a core of one point
     * with a margin; a box is a core of eight corners with none.
     */
    interface Convex {

        /**
         * {@return the point of the core that is furthest in this direction, in the axes of the part} Any of them when
         * several are. The margin is not counted. The same direction always gives the same point.
         *
         * <p>The answer is finite, and no coordinate is beyond {@link SpaceShapes#FARTHEST}. If it is not really the
         * furthest point, contacts are found late or missed, but every search still ends.
         *
         * @param direction the direction, of length one, in the axes of the part
         */
        Vec3d support(Vec3d direction);

        /**
         * {@return what the solid adds around its core, in metres: zero or more, infinite to fill all space}
         */
        double margin();
    }
}
