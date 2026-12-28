package fr.eriniumgroup.space.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.LawRef;
import org.junit.jupiter.api.Test;

class SkyVisibilityTest {
    private static final double KPA = 101.325;
    private static final double NOON = Math.PI / 2;
    private static final double MIDNIGHT = -Math.PI / 2;
    private final SkyVisibility law = BuiltinSkyVisibility.standard();

    @Test
    void noAirIsAlwaysFullyVisible() {
        for (double elevation : new double[] {MIDNIGHT, -0.1, 0, 0.1, NOON}) {
            for (double rain : new double[] {0, 0.5, 1}) {
                assertEquals(1, law.visibility(elevation, 0, rain, 0), 1e-12, elevation + " " + rain);
                assertEquals(1, law.visibility(elevation, 0, rain, 0.25), 1e-12, elevation + " " + rain);
            }
        }
    }

    @Test
    void planetsArePaleByDayUnderThickAir() {
        assertEquals(0.25, law.visibility(NOON, KPA, 0, 0.25), 1e-12);
        assertEquals(0, law.visibility(NOON, KPA, 0, 0), 1e-12);
        // Thicker than the reference is no paler; half of it hides half as much.
        assertEquals(0.25, law.visibility(NOON, 10 * KPA, 0, 0.25), 1e-12);
        assertEquals(0.625, law.visibility(NOON, KPA / 2, 0, 0.25), 1e-12);
    }

    @Test
    void everythingIsFullAtNight() {
        for (double floor : new double[] {0, 0.25, 1}) {
            assertEquals(1, law.visibility(MIDNIGHT, KPA, 0, floor), 1e-12, "floor " + floor);
            assertEquals(1, law.visibility(Math.toRadians(-12), KPA, 0, floor), 1e-12, "floor " + floor);
        }
    }

    @Test
    void twilightIsMonotone() {
        double before = law.visibility(Math.toRadians(-20), KPA, 0, 0);
        double first = before;
        for (double degrees = -19.9; degrees <= 20; degrees += 0.1) {
            double now = law.visibility(Math.toRadians(degrees), KPA, 0, 0);
            assertTrue(now <= before + 1e-12, "brighter again at " + degrees);
            // Nothing jumps: a tenth of a degree changes little.
            assertTrue(before - now < 0.02, "a jump at " + degrees);
            before = now;
        }
        assertEquals(1, first, 1e-12);
        assertEquals(0, before, 1e-12);
        // Half way between −12° and +6° it is half gone.
        assertEquals(0.5, law.visibility(Math.toRadians(-3), KPA, 0, 0), 1e-9);
    }

    @Test
    void rainHidesTheSky() {
        assertEquals(0, law.visibility(NOON, KPA, 1, 0.25), 1e-12);
        assertEquals(0, law.visibility(MIDNIGHT, KPA, 1, 0.25), 1e-12);
        assertEquals(0.5, law.visibility(MIDNIGHT, KPA, 0.5, 0), 1e-12);
        assertEquals(0.125, law.visibility(NOON, KPA, 0.5, 0.25), 1e-12);
    }

    @Test
    void badInputsAreNeutral() {
        for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertEquals(1, law.visibility(bad, KPA, 0, 0), 1e-12, "elevation " + bad);
            assertEquals(1, law.visibility(NOON, bad, 0, 0), 1e-12, "pressure " + bad);
            assertEquals(0, law.visibility(NOON, KPA, bad, 0), 1e-12, "rain " + bad);
            assertEquals(1, law.visibility(NOON, KPA, 0, bad), 1e-12, "floor " + bad);
        }
        assertEquals(1, law.visibility(NOON, -5, 0, 0), 1e-12, "a negative pressure is no air");
        assertEquals(0, law.visibility(NOON, KPA, -1, 0), 1e-12, "a negative rain is none");
        assertEquals(1, law.visibility(NOON, KPA, 0, 7), 1e-12, "a floor above one");
        assertEquals(0, law.visibility(NOON, KPA, 0, -7), 1e-12, "a floor below zero");
    }

    @Test
    void aLawTakesItsNumbersAndBadOnesAreTheUsualOnes() {
        Id id = BuiltinSkyVisibility.DAYLIGHT;
        SkyVisibility late = BuiltinSkyVisibility.of(new LawRef(id, "{\"night_degrees\":0,\"day_degrees\":10,"
                + "\"reference_pressure\":50}")).orElseThrow();
        assertEquals(1, late.visibility(0, KPA, 0, 0), 1e-12, "night still at the horizon");
        assertEquals(0, late.visibility(Math.toRadians(10), 50, 0, 0), 1e-12, "full day, thick air");
        // What is not written keeps its usual value.
        SkyVisibility partial = BuiltinSkyVisibility.of(new LawRef(id, "{\"reference_pressure\":50}")).orElseThrow();
        assertEquals(0.5, partial.visibility(Math.toRadians(-3), 50, 0, 0), 1e-9);
        for (String bad : new String[] {"{\"night_degrees\":6,\"day_degrees\":6}", "{\"reference_pressure\":0}",
            "{\"night_degrees\":\"dusk\"}", "[1]", "not json"}) {
            SkyVisibility made = BuiltinSkyVisibility.of(new LawRef(id, bad)).orElseThrow();
            assertEquals(0.5, made.visibility(Math.toRadians(-3), KPA, 0, 0), 1e-9, bad);
        }
        assertTrue(BuiltinSkyVisibility.of(new LawRef(Id.parse("t:other"), "{}")).isEmpty());
    }

    @Test
    void theElevationFollowsTheTimeOfDay() {
        assertEquals(NOON, BuiltinSkyVisibility.elevation(0), 1e-7);
        assertEquals(MIDNIGHT, BuiltinSkyVisibility.elevation(0.5), 1e-7);
        assertEquals(0, BuiltinSkyVisibility.elevation(0.25), 1e-12);
        assertEquals(0, BuiltinSkyVisibility.elevation(0.75), 1e-12);
        assertEquals(Math.toRadians(45), BuiltinSkyVisibility.elevation(0.875), 1e-9);
    }
}
