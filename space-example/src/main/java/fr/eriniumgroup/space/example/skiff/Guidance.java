package fr.eriniumgroup.space.example.skiff;

/**
 * How a pilot, human or not, points the skiff: plain arithmetic on directions, tested without a game.
 *
 * <p>The skiff pushes along its nose and turns only through {@link SkiffFlight}, so flying it anywhere is two steps:
 * choose the direction to burn toward ({@link #burn}), then turn the nose onto it ({@link #aim}). The autopilot
 * ({@link Autopilot}) does both every tick; a player does them with the stick.
 *
 * <p>Vectors are {@code double[3]}; the craft's orientation is a quaternion {@code {x, y, z, w}} that turns the craft's
 * frame (front -Z, right +X, up +Y) into the world's.
 */
public final class Guidance {
    /** How hard the stick leans on a pointing error: full stick from about 30 degrees off. */
    static final double GAIN = 2.0;
    /** Nose-on alignment (cosine) from which the thruster is opened, and where it is fully open. */
    static final double OPEN_FROM = 0.5;
    static final double OPEN_FULL = 0.85;

    private Guidance() {
    }

    /**
     * The levers that turn the nose toward a direction, and open the thruster once it points there.
     *
     * @param throttle 0 to 1
     * @param pitch    -1 to 1, positive nose up
     * @param yaw      -1 to 1, positive to the right
     */
    public record Stick(double throttle, double pitch, double yaw) {
    }

    /**
     * {@return the levers that point the craft along {@code want}}
     *
     * @param orientation the craft's orientation, {@code {x, y, z, w}}
     * @param want        the direction to point at, in the world; any length but zero
     */
    public static Stick aim(double[] orientation, double[] want) {
        double[] local = toCraft(orientation, unit(want));
        // The nose is -Z: the error is how far the wanted direction is above (pitch) and to the right of (yaw) it.
        double alignment = -local[2];
        double pitch = clamp(GAIN * local[1]);
        double yaw = clamp(GAIN * local[0]);
        if (alignment < 0 && Math.abs(local[0]) < 0.05 && Math.abs(local[1]) < 0.05) {
            // Straight behind: any way round is as good as another.
            pitch = 1;
        }
        double throttle = Math.max(0, Math.min(1, (alignment - OPEN_FROM) / (OPEN_FULL - OPEN_FROM)));
        return new Stick(throttle, pitch, yaw);
    }

    /**
     * {@return the direction to burn toward to reach a target, at the speed asked, whatever the craft is doing now} The
     * velocity the craft wants is straight at the target at {@code speed} (relative to it); the burn is what turns the
     * one it has into that one.
     *
     * @param toTarget       from the craft to the target, in metres
     * @param relativeVelocity the craft's velocity relative to the target, in m/s
     * @param speed          the speed to close at, in m/s
     */
    public static double[] burn(double[] toTarget, double[] relativeVelocity, double speed) {
        double[] direction = unit(toTarget);
        double[] change = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            change[axis] = direction[axis] * speed - relativeVelocity[axis];
        }
        return length(change) < 1e-6 ? direction : unit(change);
    }

    /** {@return a world vector in the craft's frame} */
    public static double[] toCraft(double[] q, double[] v) {
        // Turning by the inverse is turning by the conjugate: v' = v + w t + u x t, with t = 2 u x v, u = -(x, y, z).
        double ux = -q[0];
        double uy = -q[1];
        double uz = -q[2];
        double w = q[3];
        double tx = 2 * (uy * v[2] - uz * v[1]);
        double ty = 2 * (uz * v[0] - ux * v[2]);
        double tz = 2 * (ux * v[1] - uy * v[0]);
        return new double[] {
                v[0] + w * tx + (uy * tz - uz * ty),
                v[1] + w * ty + (uz * tx - ux * tz),
                v[2] + w * tz + (ux * ty - uy * tx)};
    }

    public static double length(double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    public static double[] unit(double[] v) {
        double size = length(v);
        if (!(size > 1e-12)) {
            throw new IllegalArgumentException("no direction");
        }
        return new double[] {v[0] / size, v[1] / size, v[2] / size};
    }

    private static double clamp(double value) {
        return Math.max(-1, Math.min(1, value));
    }
}
