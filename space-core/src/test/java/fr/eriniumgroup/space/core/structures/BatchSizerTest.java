package fr.eriniumgroup.space.core.structures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BatchSizerTest {
    @Test
    void theFirstBatchIsTheInitialOne() {
        assertEquals(64, new BatchSizer(8, 64, 4096).next(2_000_000));
    }

    @Test
    void theBatchFollowsTheMeasuredCostPerPlace() {
        BatchSizer sizer = new BatchSizer(8, 64, 100_000);
        for (int i = 0; i < 30; i++) {
            sizer.observe(1000, 1000L * 1000L);
        }
        int size = sizer.next(2_000_000);
        assertTrue(size > 1800 && size < 2200, "1 000 ns a place and 2 ms of budget give " + size);
        for (int i = 0; i < 60; i++) {
            sizer.observe(1000, 4000L * 1000L);
        }
        int slower = sizer.next(2_000_000);
        assertTrue(slower > 400 && slower < 700, "4 000 ns a place and 2 ms of budget give " + slower);
    }

    @Test
    void theBatchStaysBetweenItsBounds() {
        BatchSizer sizer = new BatchSizer(8, 64, 4096);
        for (int i = 0; i < 50; i++) {
            sizer.observe(100, 1);
        }
        assertEquals(4096, sizer.next(2_000_000), "an almost free place never exceeds the cap");
        for (int i = 0; i < 80; i++) {
            sizer.observe(1, 1_000_000_000L);
        }
        assertEquals(8, sizer.next(2_000_000), "a very slow place never goes under the floor");
    }

    @Test
    void anObservationWithoutPlacesOrTimeChangesNothing() {
        BatchSizer sizer = new BatchSizer(8, 64, 4096);
        sizer.observe(0, 5_000_000);
        sizer.observe(100, 0);
        sizer.observe(-3, 10);
        int size = sizer.next(2_000_000);
        assertTrue(size >= 8 && size <= 4096, "size " + size);
    }

    @Test
    void aNonsenseBudgetGivesTheFloor() {
        BatchSizer sizer = new BatchSizer(8, 64, 4096);
        sizer.observe(100, 100_000);
        assertEquals(8, sizer.next(0));
        assertEquals(8, sizer.next(-5));
    }

    @Test
    void boundsMustMakeSense() {
        assertThrows(IllegalArgumentException.class, () -> new BatchSizer(0, 1, 10));
        assertThrows(IllegalArgumentException.class, () -> new BatchSizer(10, 5, 20));
        assertThrows(IllegalArgumentException.class, () -> new BatchSizer(10, 15, 12));
    }
}
