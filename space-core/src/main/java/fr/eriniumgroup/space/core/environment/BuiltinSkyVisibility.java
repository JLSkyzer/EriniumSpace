package fr.eriniumgroup.space.core.environment;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.LawRef;
import java.util.Optional;

/** The sky visibility law the engine provides: a mechanism, a body may give its numbers. */
public final class BuiltinSkyVisibility {
    /**
     * {@code {night_degrees, day_degrees, reference_pressure}}: {@code 1 − air · day · (1 − floor)}, then
     * {@code × (1 − rain · air)}. {@code air} is the pressure over {@code reference_pressure}, at most 1. {@code day}
     * goes smoothly from 0, when the star is {@code night_degrees} above the horizon (−12, so below it) or lower, to 1
     * at {@code day_degrees} (6) or higher. The rain is weighted by the air: without air there is no rain to hide
     * anything.
     */
    public static final Id DAYLIGHT = new Id("eriniumspace", "daylight");

    private static final double NIGHT_DEGREES = -12;
    private static final double DAY_DEGREES = 6;
    /** One standard atmosphere, in kilopascals. */
    private static final double REFERENCE_KPA = 101.325;

    private static final SkyVisibility STANDARD = new Daylight(Math.toRadians(NIGHT_DEGREES),
            Math.toRadians(DAY_DEGREES), REFERENCE_KPA);

    private BuiltinSkyVisibility() {
    }

    /** {@return the law of a body that names none: {@link #DAYLIGHT} with its own numbers} */
    public static SkyVisibility standard() {
        return STANDARD;
    }

    /**
     * {@return the law {@link #DAYLIGHT}, or {@link #standard()} when the numbers cannot make one: {@code dayDegrees}
     * not above {@code nightDegrees}, a reference pressure that is not positive, a value that is not finite}
     *
     * @param nightDegrees the height of the star, in degrees, at and below which it is night
     * @param dayDegrees   the height from which it is full day
     * @param referenceKpa the pressure from which the air is as thick as it gets
     */
    public static SkyVisibility daylight(double nightDegrees, double dayDegrees, double referenceKpa) {
        if (!Double.isFinite(nightDegrees) || !Double.isFinite(dayDegrees) || !(dayDegrees > nightDegrees)
                || !(referenceKpa > 0) || !Double.isFinite(referenceKpa)) {
            return STANDARD;
        }
        return new Daylight(Math.toRadians(nightDegrees), Math.toRadians(dayDegrees), referenceKpa);
    }

    /**
     * {@return the built-in law this reference names, with its parameters, each one that is missing taking its usual
     * value; empty for a law the engine does not provide}
     *
     * @param law the reference a body carries
     */
    public static Optional<SkyVisibility> of(LawRef law) {
        if (!law.id().equals(DAYLIGHT)) {
            return Optional.empty();
        }
        JsonObject params;
        try {
            params = JsonParser.parseString(law.paramsJson()).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            return Optional.of(STANDARD);
        }
        return Optional.of(daylight(number(params, "night_degrees", NIGHT_DEGREES),
                number(params, "day_degrees", DAY_DEGREES), number(params, "reference_pressure", REFERENCE_KPA)));
    }

    /**
     * {@return the height of Minecraft's sun above the horizon, in radians, for this time of day (0 at noon, 0.5 at
     * midnight, as {@code Level.getTimeOfDay} gives it)} The light of a world follows that same number, so whoever draws
     * the star at this height draws it in step with the light.
     *
     * @param timeOfDay the share of a day elapsed since noon
     */
    public static double elevation(double timeOfDay) {
        return Math.asin(Math.cos(timeOfDay * 2 * Math.PI));
    }

    private static double number(JsonObject params, String name, double otherwise) {
        JsonElement value = params.get(name);
        if (value == null) {
            return otherwise;
        }
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsDouble() : Double.NaN;
    }

    private record Daylight(double night, double day, double reference) implements SkyVisibility {
        @Override
        public double visibility(double starElevation, double pressureKpa, double rain, double floor) {
            // An input that makes no sense takes away its own effect, and only that.
            double air = Double.isFinite(pressureKpa) ? share(pressureKpa / reference) : 0;
            double light = 0;
            if (Double.isFinite(starElevation)) {
                double t = share((starElevation - night) / (day - night));
                light = t * t * (3 - 2 * t);
            }
            double left = Double.isFinite(floor) ? share(floor) : 1;
            double wet = Double.isFinite(rain) ? share(rain) : 0;
            return share((1 - air * light * (1 - left)) * (1 - wet * air));
        }

        private static double share(double value) {
            return Math.max(0, Math.min(1, value));
        }
    }
}
