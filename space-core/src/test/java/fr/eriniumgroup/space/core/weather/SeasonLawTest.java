package fr.eriniumgroup.space.core.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.universe.Universes;
import java.util.List;
import org.junit.jupiter.api.Test;

class SeasonLawTest {

    private static double at(double seconds) {
        return SeasonLaw.chance(0.4, SeasonLaw.yearPhase(seconds, 14_400), 0.3, 0.25, Double.NaN, 0, 0);
    }

    @Test
    void seasonLawRepeatsEachYear() {
        for (long second = 0; second < 14_400; second += 450) {
            assertEquals(at(second), at(second + 14_400), 1e-9);
            assertEquals(at(second), at(second + 14_400 * 1000.0), 1e-9);
        }
        assertEquals(0.7, at(3600), 1e-9, "the peak of the year");
        assertEquals(0.1, at(10_800), 1e-9, "half a year later");
        assertEquals(0.4, at(0), 1e-9);
    }

    @Test
    void theDayMovesTheChanceAndItStaysAChance() {
        assertEquals(0.6, SeasonLaw.chance(0.5, Double.NaN, 1, 0, 0.5, 0.1, 0.5), 1e-9);
        assertEquals(0.4, SeasonLaw.chance(0.5, Double.NaN, 1, 0, 0, 0.1, 0.5), 1e-9);
        for (double phase = 0; phase < 1; phase += 0.05) {
            double chance = SeasonLaw.chance(0.5, phase, 3, 0, phase, 3, 0);
            assertTrue(chance >= 0 && chance <= 1, "chance " + chance);
        }
        assertEquals(1, SeasonLaw.chance(0.5, 0, 3, 0, Double.NaN, 0, 0), 0);
        // Des nombres impossibles ne font pas pleuvoir.
        assertEquals(0, SeasonLaw.chance(Double.NaN, 0, 0, 0, 0, 0, 0), 0);
        assertTrue(Double.isNaN(SeasonLaw.yearPhase(100, 0)));
        assertTrue(Double.isNaN(SeasonLaw.yearPhase(100, Double.NaN)));
        assertEquals(0.75, SeasonLaw.yearPhase(-25, 100), 1e-12);
    }

    private static Body.Builder body(String id) {
        return Body.builder(Id.parse(id)).radius(10);
    }

    private static Motion circle(double period) {
        return Motion.kepler(new OrbitElements(1_000, 0, 0, 0, 0, 0, period));
    }

    @Test
    void theYearOfAMoonIsThatOfItsPlanet() {
        Universe universe = Universes.of(List.of(), List.of(
                body("t:sun").luminosity(1).build(),
                body("t:planet").parent(Id.parse("t:sun")).motion(circle(14_400)).build(),
                body("t:moon").parent(Id.parse("t:planet")).motion(circle(600)).build(),
                body("t:rogue").motion(circle(900)).build(),
                body("t:still").parent(Id.parse("t:sun")).build()), new Motions()).universe();
        assertEquals(14_400, SeasonLaw.year(universe, Id.parse("t:planet")), 0);
        assertEquals(14_400, SeasonLaw.year(universe, Id.parse("t:moon")), 0);
        assertEquals(0, SeasonLaw.year(universe, Id.parse("t:sun")), 0, "a star has no year");
        assertEquals(0, SeasonLaw.year(universe, Id.parse("t:rogue")), 0, "no star above it");
        assertEquals(0, SeasonLaw.year(universe, Id.parse("t:still")), 0, "it does not go around");
        assertEquals(0, SeasonLaw.year(universe, Id.parse("t:none")), 0);
    }
}
