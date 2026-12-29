package fr.eriniumgroup.space.core.environment;

/** The radiation a star sends: it falls with the square of the distance, rises with its activity, and is shielded. */
public final class RadiationModel {
    /** At its highest activity a star sends this many times its quiet flux <em>more</em>. */
    public static final double STORM_GAIN = 1;

    private RadiationModel() {
    }

    /**
     * {@return the dose rate in sieverts per hour} {@code luminosity · (1 + activity · STORM_GAIN) · (1 − shielding)
     * / distance²}. {@code NaN} when the strength or the distance cannot be used.
     *
     * @param luminosity    the strength of the source: the dose rate it gives at one metre when quiet, in Sv/h
     * @param distance      the distance to the source, in metres
     * @param solarActivity the activity of the star, 0 or more; 1 is the strongest storm of the built-in laws
     * @param shielding     the share that is stopped, from 0 (nothing) to 1 (everything)
     */
    public static double flux(double luminosity, double distance, double solarActivity, double shielding) {
        if (!(luminosity >= 0) || luminosity == Double.POSITIVE_INFINITY || !(distance > 0)) {
            return Double.NaN;
        }
        if (shielding >= 1) {
            return 0;
        }
        double stopped = shielding > 0 ? shielding : 0;
        double activity = solarActivity > 0 ? solarActivity : 0;
        double flux = luminosity / (distance * distance) * (1 + STORM_GAIN * activity) * (1 - stopped);
        return Double.isFinite(flux) ? flux : Double.NaN;
    }
}
