package fr.eriniumgroup.space.core.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.environment.SolarLaw;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SolarLawTest {
    private static final Id SUN = Id.parse("t:sun");
    private static final Id OTHER = Id.parse("t:other");

    private static List<Double> over(SolarLaw law, Id star, long seed) {
        List<Double> values = new ArrayList<>();
        for (long second = 0; second < 40_000; second += 250) {
            values.add(law.activity(star, second, seed));
        }
        return values;
    }

    @Test
    void fixedLawIsConstant() {
        SolarLaw law = BuiltinSolarLaws.fixed(star -> star.equals(SUN) ? 0.4 : 0);
        for (long second : new long[] {0, 1, 7200, 1_000_000_000L}) {
            assertEquals(0.4, law.activity(SUN, second, 1), 0);
            assertEquals(0, law.activity(OTHER, second, 1), 0);
        }
        assertEquals(1, BuiltinSolarLaws.fixed(star -> 3).activity(SUN, 0, 1), 0);
        assertEquals(0, BuiltinSolarLaws.fixed(star -> Double.NaN).activity(SUN, 0, 1), 0);
    }

    @Test
    void seededCycleIsDeterministicForASeed() {
        SolarLaw law = BuiltinSolarLaws.seededCycle(star -> 1000);
        List<Double> first = over(law, SUN, 42);
        assertEquals(first, over(BuiltinSolarLaws.seededCycle(star -> 1000), SUN, 42));
        Set<Double> different = new HashSet<>(first);
        assertTrue(different.size() > 50, "a cycle moves: " + different.size() + " values");
        // D'un tirage au suivant sans saut.
        for (long second = 1; second < 5000; second++) {
            assertEquals(law.activity(SUN, second - 1, 42), law.activity(SUN, second, 42), 0.002);
        }
    }

    @Test
    void activityIsAlwaysInUnitRange() {
        double highest = 0;
        for (double period : new double[] {1, 7, 7200, 1e12}) {
            SolarLaw law = BuiltinSolarLaws.seededCycle(star -> period);
            for (long seed = -20; seed < 20; seed++) {
                for (long second : new long[] {Long.MIN_VALUE, -7201, -1, 0, 1, 3600, 7199, 1L << 40, Long.MAX_VALUE}) {
                    double activity = law.activity(SUN, second, seed);
                    assertTrue(activity >= 0 && activity <= 1, activity + " at " + second + " period " + period);
                    highest = Math.max(highest, activity);
                }
            }
        }
        assertTrue(highest > 0.9, "storms happen: " + highest);
        // Une période impossible : aucune activité.
        for (double period : new double[] {0, -5, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertEquals(0, BuiltinSolarLaws.seededCycle(star -> period).activity(SUN, 100, 1), 0);
        }
    }

    @Test
    void differentSeedsGiveDifferentCycles() {
        SolarLaw law = BuiltinSolarLaws.seededCycle(star -> 1000);
        assertNotEquals(over(law, SUN, 1), over(law, SUN, 2));
        assertNotEquals(over(law, SUN, 1), over(law, OTHER, 1), "two stars of a universe differ");
    }

    @Test
    void aStarsOwnSettingsReplaceTheDefaults() {
        SolarSettings.Choice usual = new SolarSettings.Choice(BuiltinSolarLaws.FIXED, 7200, 0);
        List<String> problems = new ArrayList<>();
        Map<Id, SolarSettings.Choice> read = SolarSettings.overrides(List.of(
                "t:sun law=eriniumspace:seeded_cycle period=600",
                "  t:other   activity=0.5  ",
                "t:bad activity=2",
                "t:worse period=0",
                "t:unknown colour=blue",
                "not an id=1",
                ""), usual, problems::add);
        assertEquals(Map.of(SUN, new SolarSettings.Choice(BuiltinSolarLaws.SEEDED_CYCLE, 600, 0),
                OTHER, new SolarSettings.Choice(BuiltinSolarLaws.FIXED, 7200, 0.5)), read);
        assertEquals(4, problems.size(), "one per unreadable line, none for the empty one: " + problems);
    }
}
