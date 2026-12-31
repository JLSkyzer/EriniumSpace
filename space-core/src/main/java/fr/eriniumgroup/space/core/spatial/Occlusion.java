package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;

/** Whether a body hides one place from another: a ship behind a planet, an antenna below the horizon. */
public final class Occlusion {
    private Occlusion() {
    }

    /**
     * {@return true if the straight line between two places goes through a ball}
     *
     * <p>A line that only grazes the ball, or ends on its surface, is not blocked: an antenna on the ground sees its
     * zenith, and not what is below its horizon. The rounding of a place put on the surface is forgiven, a few
     * millionths of a metre for a body the size of a star. For something that sees through an atmosphere or over
     * mountains, give another radius.
     *
     * <p>A place along the line is known to about one part in 1e15 of its length, what a {@code double} can hold: a
     * body smaller than that (a metre between two places 1e15 metres apart, ten at 1e16) may be told aside of a line
     * that goes through it.
     *
     * <p>Nothing blocks a line between two systems, nor does a body of another system.
     *
     * @param from   one end of the line
     * @param to     the other end; the order does not matter
     * @param centre the centre of the ball
     * @param radius its radius in metres: zero hides nothing, infinite hides everything in its system
     * @throws IllegalArgumentException if the radius is negative or not a number
     */
    public static boolean blocked(SpacePos from, SpacePos to, SpacePos centre, double radius) {
        if (!(radius >= 0)) {
            throw new IllegalArgumentException("the radius of a body must be zero or more: " + radius);
        }
        if (!from.system().equals(centre.system()) || !to.system().equals(centre.system())) {
            return false;
        }
        if (radius == Double.POSITIVE_INFINITY) {
            return true;
        }
        Vec3d near = Sweep.between(centre, from);
        Vec3d far = Sweep.between(centre, to);
        // Depuis le bout le plus proche, où la distance se lit telle quelle, sans le bruit de la longueur de la ligne.
        if (far.length() < near.length()) {
            Vec3d swapped = near;
            near = far;
            far = swapped;
        }
        Vec3d way = far.minus(near);
        double square = way.dot(way);
        double closest = square > 0 ? Math.max(0, Math.min(1, -near.dot(way) / square)) : 0;
        double height = Vectors.along(near, way, closest).length();
        return height < radius - 8 * Math.ulp(near.length() + radius);
    }
}
