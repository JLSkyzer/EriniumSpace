package fr.eriniumgroup.space.core.sectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.sectors.WorkBudget.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class WorkBudgetTest {
    private enum Rank { FIRST, SECOND, THIRD, LAST }

    /** L'heure n'avance que du travail fait : une unité chacun. */
    private long nanos;
    private final List<String> done = new ArrayList<>();
    private final List<String> failed = new ArrayList<>();
    private final WorkBudget<Rank> budget = new WorkBudget<>(Rank.class, () -> nanos,
            (rank, failure) -> failed.add(rank + " " + failure.getMessage()));

    private Runnable work(String name) {
        return () -> {
            nanos++;
            done.add(name);
        };
    }

    @Test
    void prioritiesRunInOrder() {
        budget.submit(Rank.LAST, work("d"));
        budget.submit(Rank.SECOND, work("b1"));
        budget.submit(Rank.SECOND, work("b2"));
        budget.submit(Rank.THIRD, work("c"));
        budget.submit(Rank.FIRST, work("a"));
        assertEquals(5, budget.waiting());
        budget.run(3, 0);
        assertEquals(List.of("a", "b1", "b2"), done);
        assertEquals(2, budget.waiting());
        budget.run(3, 0);
        assertEquals(List.of("a", "b1", "b2", "c", "d"), done);
        assertEquals(0, budget.waiting());
    }

    @Test
    void nothingIsEverDropped() {
        for (int i = 0; i < 1000; i++) {
            budget.submit(Rank.values()[i % 4], work("w" + i));
        }
        for (int run = 1; run <= 1000; run++) {
            budget.run(1, 20);
            assertEquals(run, done.size(), "one per tick");
        }
        assertEquals(IntStream.range(0, 1000).mapToObj(i -> "w" + i).sorted().toList(), done.stream().sorted().toList());
        assertEquals(0, budget.waiting());
    }

    /** Même un travail plus long que tout le budget passe : un par tick au moins. */
    @Test
    void aWorkLongerThanTheTickStillRuns() {
        nanos = 1;
        budget.submit(Rank.LAST, () -> {
            nanos += 1000;
            done.add("long");
        });
        budget.submit(Rank.LAST, work("short"));
        budget.run(1, 0);
        assertEquals(List.of("long"), done);
        budget.run(1, 0);
        assertEquals(List.of("long", "short"), done);
    }

    private int runsBefore(String name, int climbAfter, int most) {
        for (int run = 1; run <= most; run++) {
            budget.submit(Rank.FIRST, work("busy"));
            budget.run(1, climbAfter);
            if (done.contains(name)) {
                return run;
            }
        }
        return -1;
    }

    @Test
    void waitingWorkClimbs() {
        budget.submit(Rank.LAST, work("patient"));
        // Trois rangs à monter, cinq attentes chacun, puis son tour derrière ceux du premier rang.
        assertEquals(16, runsBefore("patient", 5, 100));
    }

    @Test
    void zeroNeverClimbs() {
        budget.submit(Rank.LAST, work("patient"));
        assertEquals(-1, runsBefore("patient", 0, 500));
        budget.run(1, 0);
        assertTrue(done.contains("patient"), "once nothing else is waiting");
    }

    @Test
    void zeroNanosMeansNoLimit() {
        IntStream.range(0, 1000).forEach(i -> budget.submit(Rank.LAST, work("w" + i)));
        budget.run(0, 20);
        assertEquals(1000, done.size());
    }

    @Test
    void aWorkThatThrowsLosesOnlyItself() {
        budget.submit(Rank.SECOND, () -> {
            throw new IllegalStateException("broken");
        });
        budget.submit(Rank.SECOND, work("next"));
        budget.run(0, 20);
        assertEquals(List.of("next"), done);
        assertEquals(List.of("SECOND broken"), failed);
        assertEquals(0, budget.waiting());
    }

    /** Sans limite de temps, un travail qui en demande un autre ne retient pas le tick sans fin. */
    @Test
    void whatAWorkAsksForWaitsForTheNextTick() {
        Runnable[] again = new Runnable[1];
        again[0] = () -> {
            work("again").run();
            if (done.size() < 50) {
                budget.submit(Rank.FIRST, again[0]);
            }
        };
        budget.submit(Rank.LAST, again[0]);
        budget.run(0, 0);
        assertEquals(1, done.size());
        assertEquals(1, budget.waiting());
        budget.run(0, 0);
        assertEquals(2, done.size());
    }

    private WorkBudget.Work steps(String name, int count) {
        int[] left = {count};
        return () -> {
            work(name).run();
            return --left[0] == 0 ? Step.DONE : Step.MORE;
        };
    }

    @Test
    void longWorksOfOneRankTakeTurns() {
        budget.submitSteps(Rank.SECOND, steps("a", 3));
        budget.submitSteps(Rank.SECOND, steps("b", 2));
        budget.submitSteps(Rank.THIRD, steps("c", 1));
        budget.run(4, 0);
        assertEquals(List.of("a", "b", "a", "b"), done);
        budget.run(4, 0);
        assertEquals(List.of("a", "b", "a", "b", "a", "c"), done);
        assertEquals(0, budget.waiting());
    }

    @Test
    void whatCannotRunNowKeepsItsPlace() {
        boolean[] ready = {false};
        int[] asked = {0};
        budget.submitSteps(Rank.LAST, () -> {
            asked[0]++;
            if (!ready[0]) {
                return Step.LATER;
            }
            done.add("at last");
            return Step.DONE;
        });
        budget.submit(Rank.LAST, work("other"));
        budget.run(0, 2);
        assertEquals(1, asked[0], "asked once in a tick");
        assertEquals(List.of("other"), done);
        assertEquals(1, budget.waiting());
        for (int run = 0; run < 5; run++) {
            budget.run(0, 2);
        }
        ready[0] = true;
        budget.submit(Rank.FIRST, work("newer"));
        budget.run(0, 2);
        assertEquals(List.of("other", "at last", "newer"), done, "it climbed to the first rank while it waited");
    }

    /** Monté parce qu'il attendait, un long travail reprend son rang dès qu'il a avancé. */
    @Test
    void aLongWorkGoesBackToItsRankOnceServed() {
        budget.submitSteps(Rank.LAST, steps("long", 100));
        runsBefore("long", 1, 100);
        assertTrue(done.contains("long"));
        done.clear();
        budget.submit(Rank.SECOND, work("second"));
        budget.submit(Rank.THIRD, work("third"));
        budget.run(1, 0);
        budget.run(1, 0);
        budget.run(1, 0);
        assertFalse(done.subList(0, 2).contains("long"), done.toString());
    }

    /** Un travail permanent, monté parce qu'il attendait, retrouve son rang une fois qu'il est passé. */
    @Test
    void aPermanentWorkGoesBackToItsRankOnceServed() {
        budget.submitSteps(Rank.LAST, () -> {
            work("permanent").run();
            return Step.NEXT;
        });
        assertTrue(runsBefore("permanent", 1, 100) > 1);
        done.clear();
        budget.submit(Rank.SECOND, work("second"));
        budget.submit(Rank.THIRD, work("third"));
        budget.run(1, 0);
        budget.run(1, 0);
        budget.run(1, 0);
        assertFalse(done.subList(0, 2).contains("permanent"), done.toString());
        assertEquals(1, budget.waiting(), "it is still there");
    }

    /** Sans limite de temps non plus, un travail permanent ne passe qu'une fois par tick. */
    @Test
    void aPermanentWorkRunsOnceATick() {
        budget.submitSteps(Rank.LAST, () -> {
            work("permanent").run();
            return done.size() % 2 == 0 ? Step.NEXT : Step.MORE;
        });
        budget.run(0, 0);
        assertEquals(2, done.size());
        budget.run(0, 0);
        assertEquals(4, done.size());
    }
}
