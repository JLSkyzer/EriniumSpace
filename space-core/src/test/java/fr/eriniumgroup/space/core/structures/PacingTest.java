package fr.eriniumgroup.space.core.structures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PacingTest {
    @Test
    void withoutARhythmTheBudgetAloneDecides() {
        Pacing pacing = new Pacing(0);
        assertEquals(4096, pacing.grant(4096));
        pacing.spent(4096);
        assertEquals(17, pacing.grant(17));
    }

    @Test
    void aSecondOfTicksPaysExactlyTheRhythm() {
        for (int rhythm : new int[] {1, 5, 19, 20, 21, 30, 100, 777, 10_000}) {
            Pacing pacing = new Pacing(rhythm);
            int total = 0;
            for (int tick = 0; tick < 20; tick++) {
                int granted = pacing.grant(Integer.MAX_VALUE);
                total += granted;
                pacing.spent(granted);
            }
            assertEquals(rhythm, total, "rhythm " + rhythm + " blocks per second over 20 ticks");
        }
    }

    @Test
    void theBudgetCapsWhatTheRhythmAllows() {
        Pacing pacing = new Pacing(10_000);
        assertEquals(64, pacing.grant(64), "10 000 a second is 500 a tick, but the budget says 64");
        pacing.spent(64);
        int next = pacing.grant(64);
        assertEquals(64, next);
    }

    @Test
    void whatIsNotSpentIsOwedButOnlyForAMoment() {
        Pacing pacing = new Pacing(40);
        // Un travail qui attend son disque pendant 100 ticks n'a pas ensuite 4 secondes de retard à rattraper d'un coup.
        for (int tick = 0; tick < 100; tick++) {
            pacing.grant(Integer.MAX_VALUE);
        }
        int granted = pacing.grant(Integer.MAX_VALUE);
        assertTrue(granted <= 2 * 40 / 20 + 2, "a long wait left a debt of " + granted + " blocks");
        assertTrue(granted >= 2, "the rhythm gave nothing after a wait: " + granted);
    }

    @Test
    void aNegativeRhythmIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Pacing(-1));
    }
}
