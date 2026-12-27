package fr.eriniumgroup.space.core.environment;

/**
 * Temperatures from the light a body receives. A deliberately simple model: a mod that wants another one replaces the
 * temperature with an environment provider.
 */
public final class ThermalModel {
    /** The Stefan-Boltzmann constant, in W·m⁻²·K⁻⁴. */
    public static final double STEFAN_BOLTZMANN = 5.670374419e-8;
    /** Without air, noon is this share of the mean temperature above it, and night as much below. */
    public static final double DAY_NIGHT_SWING = 0.5;
    /** The pressure, in kilopascals, that halves the difference between day and night. */
    public static final double SWING_HALVING_KPA = 10;

    private ThermalModel() {
    }

    /**
     * {@return the mean temperature in kelvins of a body lit by a star} It is the temperature of a sphere that emits
     * what it absorbs, plus the greenhouse warming: nothing absorbed gives zero, without greenhouse either. {@code NaN}
     * when the luminosity or the distance cannot be used.
     *
     * @param luminosity the power the star emits, in watts; a game universe whose distances are compressed scales it
     * @param distance   the distance to the star, in metres
     * @param albedo     the share of the light that is reflected, from 0 to 1
     * @param greenhouse the kelvins the atmosphere adds
     */
    public static double equilibrium(double luminosity, double distance, double albedo, double greenhouse) {
        if (!(luminosity >= 0) || luminosity == Double.POSITIVE_INFINITY || !(distance > 0)) {
            return Double.NaN;
        }
        double absorbed = luminosity * (1 - share(albedo, 0));
        if (absorbed == 0) {
            return 0;
        }
        double temperature = Math.pow(absorbed / (16 * Math.PI * STEFAN_BOLTZMANN * distance * distance), 0.25);
        if (!Double.isFinite(temperature)) {
            return Double.NaN;
        }
        boolean warmed = temperature > 0 && greenhouse > 0 && Double.isFinite(greenhouse);
        return warmed ? temperature + greenhouse : temperature;
    }

    /**
     * {@return the temperature in kelvins of a place, given the mean temperature and how much sun it gets} The thicker
     * the air, the closer day, night and shadow are to the mean. {@code NaN} when the mean cannot be used.
     *
     * @param base        the mean temperature, in kelvins
     * @param sunFactor   from 0 (night, shadow) to 1 (sun overhead); {@code NaN} counts as halfway
     * @param pressureKpa the pressure at the place, in kilopascals; {@code NaN} counts as no air
     */
    public static double local(double base, double sunFactor, double pressureKpa) {
        if (!(base >= 0) || base == Double.POSITIVE_INFINITY) {
            return Double.NaN;
        }
        double pressure = pressureKpa > 0 ? pressureKpa : 0;
        double damping = SWING_HALVING_KPA / (SWING_HALVING_KPA + pressure);
        return base * (1 + DAY_NIGHT_SWING * (2 * share(sunFactor, 0.5) - 1) * damping);
    }

    private static double share(double value, double otherwise) {
        return Double.isNaN(value) ? otherwise : Math.max(0, Math.min(1, value));
    }
}
