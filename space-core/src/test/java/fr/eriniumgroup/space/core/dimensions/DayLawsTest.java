package fr.eriniumgroup.space.core.dimensions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.MathContext;
import org.junit.jupiter.api.Test;

class DayLawsTest {
    private static final double DAY = 86_400;
    private static final long TICKS = 24_000;

    @Test
    void atTimeZeroTheDayIsAtItsPhase() {
        assertEquals(0, DayLaws.rotation(0, DAY, 0, TICKS));
        assertEquals(6_000, DayLaws.rotation(0, DAY, 0.25, TICKS));
    }

    @Test
    void halfAPeriodLaterTheDayHasAdvancedByHalfADay() {
        assertEquals(12_000, DayLaws.rotation(DAY / 2, DAY, 0, TICKS));
        assertEquals(18_000, DayLaws.rotation(DAY / 2, DAY, 0.25, TICKS));
    }

    @Test
    void turnsAreCountedSoThatTheMoonPhaseCanFollow() {
        assertEquals(3 * TICKS + 6_000, DayLaws.rotation(3.25 * DAY, DAY, 0, TICKS));
    }

    @Test
    void theTimeIsContinuousFromOneSecondToTheNext() {
        long previous = DayLaws.rotation(0, DAY, 0, TICKS);
        for (int second = 1; second <= 3_000; second++) {
            long now = DayLaws.rotation(second, DAY, 0, TICKS);
            // 24 000 ticks pour 86 400 s : 0,2777… tick par seconde, jamais deux ticks d'un coup.
            assertTrue(now - previous >= 0 && now - previous <= 1, "jump of " + (now - previous) + " at " + second);
            previous = now;
        }
    }

    @Test
    void aFasterBodyTurnsFaster() {
        assertEquals(12_000, DayLaws.rotation(1_200, 2_400, 0, TICKS));
        assertEquals(6_000, DayLaws.rotation(600, 2_400, 0, TICKS));
    }

    @Test
    void aNegativePeriodTurnsTheOtherWay() {
        long start = DayLaws.rotation(0, -DAY, 0.5, TICKS);
        long later = DayLaws.rotation(DAY / 4, -DAY, 0.5, TICKS);
        assertEquals(12_000, start);
        assertEquals(6_000, later);
    }

    @Test
    void aRetrogradeRotationNeverGoesBelowZeroAndKeepsTheTimeOfDay() {
        for (double t = 0; t < 3 * DAY; t += 997) {
            long ticks = DayLaws.rotation(t, -DAY, 0.1, TICKS);
            assertTrue(ticks >= 0, "negative day time at " + t + ": " + ticks);
            double turns = 0.1 - t / DAY;
            long expected = Math.floorMod((long) Math.floor(turns * TICKS), TICKS);
            assertTrue(Math.abs(expected - ticks % TICKS) <= 1, "time of day at " + t + ": " + expected + " / " + ticks);
        }
    }

    @Test
    void aPeriodOfZeroFreezesTheDayAtItsPhase() {
        assertEquals(9_000, DayLaws.rotation(0, 0, 0.375, TICKS));
        assertEquals(9_000, DayLaws.rotation(1e9, 0, 0.375, TICKS));
    }

    @Test
    void aTrillionSecondsIsRightToOneTick() {
        double t = 1e12;
        BigDecimal turns = new BigDecimal(t).divide(new BigDecimal(DAY), MathContext.DECIMAL128)
                .add(new BigDecimal("0.125"));
        long exact = turns.multiply(BigDecimal.valueOf(TICKS)).setScale(0, java.math.RoundingMode.FLOOR).longValueExact();
        long found = DayLaws.rotation(t, DAY, 0.125, TICKS);
        assertTrue(Math.abs(exact - found) <= 1, "exact " + exact + ", found " + found);
    }

    @Test
    void aPhaseOutsideOneTurnIsBroughtBack() {
        assertEquals(DayLaws.rotation(0, DAY, 0.25, TICKS), DayLaws.rotation(0, DAY, 1.25, TICKS));
        assertEquals(DayLaws.rotation(0, DAY, 0.75, TICKS), DayLaws.rotation(0, DAY, -0.25, TICKS));
    }

    @Test
    void absurdArgumentsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> DayLaws.rotation(Double.NaN, DAY, 0, TICKS));
        assertThrows(IllegalArgumentException.class, () -> DayLaws.rotation(0, Double.NaN, 0, TICKS));
        assertThrows(IllegalArgumentException.class, () -> DayLaws.rotation(0, Double.POSITIVE_INFINITY, 0, TICKS));
        assertThrows(IllegalArgumentException.class, () -> DayLaws.rotation(0, DAY, Double.NaN, TICKS));
        assertThrows(IllegalArgumentException.class, () -> DayLaws.rotation(0, DAY, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> DayLaws.rotation(0, DAY, 0, -24_000));
    }
}
