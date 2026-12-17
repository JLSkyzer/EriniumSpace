package fr.eriniumgroup.space.core.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class UniverseClockTest {
    @Test
    void advancesAtItsRate() {
        UniverseClock clock = new UniverseClock(100, 10);
        clock.advance(2);
        assertEquals(120, clock.time());
        clock.advance(-5);
        clock.advance(Double.NaN);
        assertEquals(120, clock.time());
    }

    @Test
    void catchUpAddsRealDowntimeTimesRate() {
        UniverseClock clock = new UniverseClock(0, 2);
        clock.catchUp(1_000, 61_000);
        assertEquals(120, clock.time());
    }

    @Test
    void clockGoingBackwardsAddsNothing() {
        UniverseClock clock = new UniverseClock(50, 2);
        clock.catchUp(61_000, 1_000);
        assertEquals(50, clock.time());
    }

    @Test
    void yearsOfDowntimeStayFinite() {
        UniverseClock clock = new UniverseClock(0, 1);
        long tenYears = 10L * 365 * 24 * 3600;
        clock.catchUp(0, tenYears * 1000);
        assertEquals((double) tenYears, clock.time());
    }

    @Test
    void rejectsImpossibleRates() {
        UniverseClock clock = new UniverseClock(0, 1);
        assertThrows(IllegalArgumentException.class, () -> clock.setRate(-1));
        assertThrows(IllegalArgumentException.class, () -> clock.setRate(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> clock.setRate(100_001));
        clock.setRate(0);
        clock.advance(10);
        assertEquals(0, clock.time());
    }
}
