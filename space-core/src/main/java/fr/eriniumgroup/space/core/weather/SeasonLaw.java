package fr.eriniumgroup.space.core.weather;

import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.motion.Motion;

/**
 * How the chance of rain moves with the time of the year and of the day of a body: a mechanism, the numbers come from
 * the world's settings.
 */
public final class SeasonLaw {
    private static final int DEEPEST = 32;

    private SeasonLaw() {
    }

    /**
     * {@return the part of the year gone by, in [0 ; 1[, or {@code NaN} when there is no year}
     *
     * @param universeSeconds the time of the universe
     * @param yearSeconds     the length of the year, 0 or less for none
     */
    public static double yearPhase(double universeSeconds, double yearSeconds) {
        if (!(yearSeconds > 0) || yearSeconds == Double.POSITIVE_INFINITY || !Double.isFinite(universeSeconds)) {
            return Double.NaN;
        }
        double turns = universeSeconds / yearSeconds;
        return turns - Math.floor(turns);
    }

    /**
     * {@return the chance of rain, from 0 to 1} {@code base}, plus {@code season} at the peak of the year and minus it
     * half a year later, plus {@code daily} likewise over the day.
     *
     * @param base       the chance without any season nor time of day
     * @param yearPhase  the part of the year gone by, {@code NaN} for none
     * @param season     how much the year moves the chance
     * @param seasonPeak the part of the year where it rains most
     * @param dayPhase   the part of the day gone by, {@code NaN} for none
     * @param daily      how much the day moves the chance
     * @param dayPeak    the part of the day where it rains most
     */
    public static double chance(double base, double yearPhase, double season, double seasonPeak, double dayPhase,
            double daily, double dayPeak) {
        double chance = base + wave(yearPhase, season, seasonPeak) + wave(dayPhase, daily, dayPeak);
        return chance > 0 ? Math.min(chance, 1) : 0;
    }

    /** Ce qu'un cycle ajoute à la chance : rien sans cycle ni nombres. */
    private static double wave(double phase, double amplitude, double peak) {
        double added = amplitude * Math.cos(2 * Math.PI * (phase - peak));
        return Double.isFinite(added) ? added : 0;
    }

    /**
     * {@return the length of the year of a body in seconds of universe time: the period of the closed orbit that goes
     * around a shining body, found by going up its parents (the year of a moon is that of its planet); 0 when there is
     * none}
     *
     * @param universe the universe
     * @param body     the body
     */
    public static double year(Universe universe, Id body) {
        Body child = universe.body(body).orElse(null);
        // Un data pack peut faire une boucle de parents : on ne remonte pas sans fin.
        for (int depth = 0; child != null && depth < DEEPEST; depth++) {
            Body parent = child.parent().flatMap(universe::body).orElse(null);
            if (parent == null) {
                return 0;
            }
            if (parent.luminosity() > 0) {
                return period(child.motion());
            }
            child = parent;
        }
        return 0;
    }

    private static double period(Motion motion) {
        if (!motion.type().equals(Motion.KEPLER)) {
            return 0;
        }
        try {
            double period = JsonParser.parseString(motion.params()).getAsJsonObject().get("period").getAsDouble();
            return period > 0 && Double.isFinite(period) ? period : 0;
        } catch (RuntimeException unreadable) {
            return 0;
        }
    }
}
