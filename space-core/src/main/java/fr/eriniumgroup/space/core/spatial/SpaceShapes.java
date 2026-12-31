package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.List;

/**
 * The usual shapes, in metres. Any other is a {@link SpaceShape} a mod writes; its parts and those made here mix freely
 * in a {@link #compound}. The convex solid of a simple shape is {@code SpaceShapes.box(half).parts().get(0).convex()}.
 *
 * <p>A size may be zero (a ball of radius zero is a point, a flat box is a plate), and a radius or a margin may be
 * infinite: the shape then fills all space.
 */
public final class SpaceShapes {
    /**
     * The furthest a point of a shape may be from its origin on each axis, in metres. Not a rule of the game, but what
     * a double can hold: the search for the nearest points multiplies lengths together, and must do so without ever
     * reaching infinity.
     */
    public static final double FARTHEST = 1e75;

    /** Ce que l'arrondi, et une orientation unitaire au mieux à 1e-12 près, peuvent ajouter à une longueur. */
    private static final double ROUNDING = 4e-12;

    private SpaceShapes() {
    }

    /**
     * {@return a ball around the position of the thing}
     *
     * @param radius its radius in metres, zero or more, infinite to fill all space
     * @throws IllegalArgumentException if it is negative or not a number
     */
    public static SpaceShape sphere(double radius) {
        return simple(new Points(List.of(Vec3d.ZERO), radius));
    }

    /**
     * {@return a rod with round ends: all that is within a distance of a segment}
     *
     * @param a      one end of the segment, in metres in the axes of the thing
     * @param b      the other end, which may be the same
     * @param radius the distance to the segment in metres, zero or more
     * @throws IllegalArgumentException if an end is not finite or beyond {@link #FARTHEST}, or if the radius is
     *                                  negative or not a number
     */
    public static SpaceShape capsule(Vec3d a, Vec3d b, double radius) {
        return simple(new Points(List.of(a, b), radius));
    }

    /**
     * {@return a box around the position of the thing, along its axes}
     *
     * @param half half its size on each axis, in metres, zero or more
     * @throws IllegalArgumentException if a size is negative, not finite or beyond {@link #FARTHEST}
     */
    public static SpaceShape box(Vec3d half) {
        return simple(new Cuboid(half));
    }

    /**
     * {@return the smallest convex solid that holds all these points, grown by a margin all around} One point makes a
     * ball, two a rod, points of one plane a plate.
     *
     * @param points at least one point, in metres in the axes of the thing; those inside the solid are allowed and only
     *               cost time
     * @param margin what is added all around, in metres, zero or more
     * @throws IllegalArgumentException if there is no point, if one is not finite or beyond {@link #FARTHEST}, or if
     *                                  the margin is negative or not a number
     */
    public static SpaceShape hull(List<Vec3d> points, double margin) {
        return simple(new Points(points, margin));
    }

    /**
     * {@return several convex parts that make one shape} This is how a shape that is not convex is made. The parts may
     * overlap or be apart. The part of a mod is measured here by asking its furthest points.
     *
     * @param parts at least one part, each where it sits in the shape
     * @throws IllegalArgumentException if there is no part, or if a part breaks what {@link SpaceShape.Convex} asks
     */
    public static SpaceShape compound(List<SpaceShape.Part> parts) {
        List<SpaceShape.Part> kept = List.copyOf(parts);
        double radius = 0;
        for (SpaceShape.Part part : kept) {
            radius = Math.max(radius, reach(part));
        }
        return new Made(radius, kept);
    }

    /** Refuse une marge ou un rayon négatif ou indéfini. */
    static double requireMargin(double margin) {
        if (!(margin >= 0)) {
            throw new IllegalArgumentException("a radius or a margin must be zero or more: " + margin);
        }
        return margin;
    }

    private static SpaceShape simple(Measured convex) {
        return new Made(convex.reach(), List.of(new SpaceShape.Part(Vec3d.ZERO, Quat.IDENTITY, convex)));
    }

    /** Jusqu'où va cette partie depuis l'origine de la forme : le plus serré de deux majorants. */
    private static double reach(SpaceShape.Part part) {
        double[] corner = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            for (int side = -1; side <= 1; side += 2) {
                Vec3d way = new Vec3d(axis == 0 ? side : 0, axis == 1 ? side : 0, axis == 2 ? side : 0);
                Vec3d local = Vectors.require(part.convex().support(part.turn().conjugate().rotate(way)),
                        "a support point");
                double far = part.turn().rotate(local).plus(part.offset()).dot(way);
                corner[axis] = Math.max(corner[axis], far);
            }
        }
        double reach = new Vec3d(corner[0], corner[1], corner[2]).length() + requireMargin(part.convex().margin());
        if (part.convex() instanceof Measured measured) {
            reach = Math.min(reach, part.offset().length() + measured.reach());
        }
        return reach * (1 + ROUNDING);
    }

    private record Made(double radius, List<SpaceShape.Part> parts) implements SpaceShape {
        Made {
            if (parts.isEmpty()) {
                throw new IllegalArgumentException("a shape needs at least one part");
            }
        }
    }

    /** Un solide dont on connaît le point le plus lointain sans le chercher. */
    private interface Measured extends SpaceShape.Convex {
        double reach();
    }

    private record Points(List<Vec3d> points, double margin) implements Measured {
        Points {
            points = List.copyOf(points);
            if (points.isEmpty()) {
                throw new IllegalArgumentException("a hull needs at least one point");
            }
            points.forEach(point -> Vectors.require(point, "a point of a shape"));
            requireMargin(margin);
        }

        @Override
        public Vec3d support(Vec3d direction) {
            Vec3d best = points.get(0);
            double furthest = best.dot(direction);
            for (int i = 1; i < points.size(); i++) {
                double far = points.get(i).dot(direction);
                if (far > furthest) {
                    furthest = far;
                    best = points.get(i);
                }
            }
            return best;
        }

        @Override
        public double reach() {
            double furthest = 0;
            for (Vec3d point : points) {
                furthest = Math.max(furthest, point.length());
            }
            return furthest + margin;
        }
    }

    private record Cuboid(Vec3d half) implements Measured {
        Cuboid {
            Vectors.require(half, "half the size of a box");
            if (!(half.x() >= 0 && half.y() >= 0 && half.z() >= 0)) {
                throw new IllegalArgumentException("half the size of a box must be zero or more: " + half);
            }
        }

        @Override
        public Vec3d support(Vec3d direction) {
            return new Vec3d(Math.copySign(half.x(), direction.x()), Math.copySign(half.y(), direction.y()),
                    Math.copySign(half.z(), direction.z()));
        }

        @Override
        public double margin() {
            return 0;
        }

        @Override
        public double reach() {
            return half.length();
        }
    }
}
