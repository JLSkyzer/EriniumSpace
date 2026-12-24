package fr.eriniumgroup.space.core.dimensions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WeatherLawsTest {
    private static final double PERIOD = 600;

    @Test
    void theSameArgumentsGiveTheSameWeather() {
        for (int i = 0; i < 200; i++) {
            assertEquals(WeatherLaws.seededCycle(42, i * 37.0, PERIOD, 0.4, 0.5),
                    WeatherLaws.seededCycle(42, i * 37.0, PERIOD, 0.4, 0.5));
        }
    }

    @Test
    void aChanceOfZeroNeverRainsAndAChanceOfOneAlwaysDoes() {
        for (int i = 0; i < 2_000; i++) {
            assertEquals(0f, WeatherLaws.seededCycle(7, i * PERIOD, PERIOD, 0, 1).rain());
            assertEquals(1f, WeatherLaws.seededCycle(7, i * PERIOD, PERIOD, 1, 0).rain());
        }
    }

    @Test
    void thunderNeedsRainAndComesWhenItsChanceIsOne() {
        for (int i = 0; i < 2_000; i++) {
            WeatherState dry = WeatherLaws.seededCycle(9, i * PERIOD, PERIOD, 0, 1);
            assertEquals(0f, dry.thunder(), "thunder without rain at " + i);
            WeatherState storm = WeatherLaws.seededCycle(9, i * PERIOD, PERIOD, 1, 1);
            assertEquals(1f, storm.thunder());
            WeatherState rain = WeatherLaws.seededCycle(9, i * PERIOD, PERIOD, 1, 0);
            assertEquals(0f, rain.thunder());
        }
    }

    @Test
    void thunderNeverComesWithoutRainWhateverTheChances() {
        for (int i = 0; i < 5_000; i++) {
            WeatherState state = WeatherLaws.seededCycle(i, i * 13.0, PERIOD, 0.3, 0.6);
            assertTrue(state.rain() > 0 || state.thunder() == 0, "thunder without rain: seed " + i);
        }
    }

    @Test
    void theWeatherOnlyChangesAtThePeriodBoundaries() {
        WeatherState first = WeatherLaws.seededCycle(5, 0, PERIOD, 0.5, 0.5);
        for (double t = 0; t < PERIOD; t += 7.5) {
            assertEquals(first, WeatherLaws.seededCycle(5, t, PERIOD, 0.5, 0.5), "changed inside the period at " + t);
        }
        // Et d'une période à l'autre, il change au moins parfois.
        int changes = 0;
        WeatherState previous = first;
        for (int i = 1; i < 200; i++) {
            WeatherState now = WeatherLaws.seededCycle(5, i * PERIOD, PERIOD, 0.5, 0.5);
            if (!now.equals(previous)) {
                changes++;
            }
            previous = now;
        }
        assertTrue(changes > 20, "the weather never changes: " + changes);
    }

    @Test
    void theChanceIsRoughlyTheShareOfRainyPeriods() {
        int rainy = 0;
        int periods = 20_000;
        for (int i = 0; i < periods; i++) {
            if (WeatherLaws.seededCycle(1234, i * PERIOD, PERIOD, 0.25, 0).rain() > 0) {
                rainy++;
            }
        }
        double share = rainy / (double) periods;
        assertTrue(share > 0.22 && share < 0.28, "share of rain: " + share);
    }

    @Test
    void twoSeedsTwoWeathers() {
        boolean differs = false;
        for (int i = 0; i < 200 && !differs; i++) {
            differs = !WeatherLaws.seededCycle(1, i * PERIOD, PERIOD, 0.5, 0.5)
                    .equals(WeatherLaws.seededCycle(2, i * PERIOD, PERIOD, 0.5, 0.5));
        }
        assertTrue(differs);
    }

    @Test
    void aTimeBeforeZeroStillHasAWeather() {
        WeatherState before = WeatherLaws.seededCycle(3, -PERIOD * 5, PERIOD, 0.5, 0.5);
        assertEquals(before, WeatherLaws.seededCycle(3, -PERIOD * 5 + 1, PERIOD, 0.5, 0.5));
        assertFalse(Float.isNaN(before.rain()));
    }

    @Test
    void absurdArgumentsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> WeatherLaws.seededCycle(1, 0, 0, 0.5, 0.5));
        assertThrows(IllegalArgumentException.class, () -> WeatherLaws.seededCycle(1, 0, -5, 0.5, 0.5));
        assertThrows(IllegalArgumentException.class, () -> WeatherLaws.seededCycle(1, 0, Double.NaN, 0.5, 0.5));
        assertThrows(IllegalArgumentException.class, () -> WeatherLaws.seededCycle(1, Double.NaN, 5, 0.5, 0.5));
        assertThrows(IllegalArgumentException.class, () -> WeatherLaws.seededCycle(1, 0, 5, -0.1, 0.5));
        assertThrows(IllegalArgumentException.class, () -> WeatherLaws.seededCycle(1, 0, 5, 0.5, 1.1));
        assertThrows(IllegalArgumentException.class, () -> new WeatherState(2f, 0f));
        assertThrows(IllegalArgumentException.class, () -> new WeatherState(0f, Float.NaN));
    }
}
