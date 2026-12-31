package fr.eriniumgroup.space.core.collisions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StepPlanTest {

    @Test
    void aHugeStepIsCutInPieces() {
        assertEquals(new StepPlan(1, false), StepPlan.of(0.05, 60, 64));
        assertEquals(new StepPlan(1, false), StepPlan.of(60, 60, 64));
        assertEquals(new StepPlan(2, false), StepPlan.of(60.01, 60, 64));
        assertEquals(new StepPlan(60, false), StepPlan.of(3600, 60, 64));
        assertEquals(new StepPlan(64, true), StepPlan.of(1e6, 60, 64));
    }

    @Test
    void zeroIsNoLimit() {
        assertEquals(new StepPlan(1, false), StepPlan.of(1e6, 0, 64), "a step that is never cut");
        assertEquals(new StepPlan(16667, false), StepPlan.of(1e6, 60, 0), "as many pieces as it takes");
        StepPlan endless = StepPlan.of(1e300, 60, 0);
        assertTrue(endless.pieces() > 1_000_000 && endless.coarse(), endless.toString());
    }

    /** Les morceaux se suivent sans trou, et le dernier finit exactement à la fin du pas. */
    @Test
    void piecesFollowEachOther() {
        StepPlan plan = StepPlan.of(1000.0 / 3, 60, 64);
        double from = 1e9 + 0.1;
        double to = from + 1000.0 / 3;
        double last = from;
        for (int piece = 0; piece < plan.pieces(); piece++) {
            double end = plan.end(from, to, piece);
            assertTrue(end > last && end - last <= 60.0001, "piece " + piece + " from " + last + " to " + end);
            last = end;
        }
        assertEquals(6, plan.pieces());
        assertEquals(to, last);
    }

    @Test
    void aStepOfNoTimeIsOnePiece() {
        assertEquals(new StepPlan(1, false), StepPlan.of(0, 60, 64));
        assertFalse(StepPlan.of(0, 0, 0).coarse());
    }
}
