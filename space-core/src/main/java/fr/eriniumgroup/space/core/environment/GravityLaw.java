package fr.eriniumgroup.space.core.environment;

/** Gravity above a body. */
public final class GravityLaw {
    private GravityLaw() {
    }

    /**
     * {@return the gravity in m/s² at this altitude} With falloff it decreases with the square of the distance to the
     * centre: {@code g₀ · (R / (R + h))²}. A negative gravity pushes away and weakens the same way. The result is always a
     * finite number: a surface gravity that is not one (not a number, infinite) gives zero; without a usable radius, below
     * the surface or at an unknown altitude, the surface gravity is returned.
     *
     * @param surfaceGravity the gravity at the surface, in m/s²
     * @param radius         the radius of the body, in metres
     * @param altitude       the altitude above the surface, in metres
     * @param falloff        false to keep the surface gravity at every altitude
     */
    public static double at(double surfaceGravity, double radius, double altitude, boolean falloff) {
        if (!Double.isFinite(surfaceGravity) || surfaceGravity == 0) {
            return 0;
        }
        // Written with "not greater than" so that NaN falls here too.
        if (!falloff || !(radius > 0) || radius == Double.POSITIVE_INFINITY || !(altitude > 0)) {
            return surfaceGravity;
        }
        double ratio = radius / (radius + altitude);
        return surfaceGravity * ratio * ratio;
    }
}
