package fr.eriniumgroup.space.core.sectors;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

/**
 * Le travail qui peut attendre un tick : fait par rang, du premier au dernier de l'énumération, tant que le temps du
 * tick n'est pas passé. Rien n'est jamais oublié, et ce qui attend trop longtemps monte d'un rang.
 *
 * @param <P> les rangs, le plus pressé d'abord
 */
public final class WorkBudget<P extends Enum<P>> {
    /** Où en est un travail après une étape. */
    public enum Step {
        /** Il est fini. */
        DONE,
        /** Il lui en reste : il repasse derrière ceux de son rang. */
        MORE,
        /** Il ne peut rien faire dans ce tick : il garde sa place pour le prochain. */
        LATER,
        /**
         * Il a fait ce qu'il avait à faire dans ce tick et en aura d'autre au prochain : un travail qui dure toujours. Il
         * reprend sa place derrière ceux de son rang, comme s'il venait d'arriver.
         */
        NEXT
    }

    /** Un travail en plusieurs étapes, courtes : le temps du tick n'est regardé qu'entre deux. */
    @FunctionalInterface
    public interface Work {
        Step step();
    }

    private final class Entry {
        final Work work;
        final P rank;
        /** Le tour où il est entré dans le rang où il attend. */
        long entered;

        Entry(Work work, P rank) {
            this.work = work;
            this.rank = rank;
            this.entered = round;
        }
    }

    private final LongSupplier nanos;
    private final BiConsumer<P, RuntimeException> onFailure;
    private final List<Deque<Entry>> queues = new ArrayList<>();
    /** Pour le tour suivant : ce qui est demandé pendant celui-ci, qui retiendrait le tick sans fin, et ce qui dure. */
    private final List<Entry> arriving = new ArrayList<>();
    private long round;
    private boolean running;

    /**
     * @param nanos     l'heure, en nanosecondes
     * @param onFailure à qui dire qu'un travail a levé : il est perdu, les autres continuent
     */
    public WorkBudget(Class<P> ranks, LongSupplier nanos, BiConsumer<P, RuntimeException> onFailure) {
        this.nanos = Objects.requireNonNull(nanos, "nanos");
        this.onFailure = Objects.requireNonNull(onFailure, "onFailure");
        for (int i = 0; i < ranks.getEnumConstants().length; i++) {
            queues.add(new ArrayDeque<>());
        }
    }

    public void submit(P rank, Runnable work) {
        Objects.requireNonNull(work, "work");
        submitSteps(rank, () -> {
            work.run();
            return Step.DONE;
        });
    }

    public void submitSteps(P rank, Work work) {
        Entry entry = new Entry(Objects.requireNonNull(work, "work"), rank);
        if (running) {
            arriving.add(entry);
        } else {
            queues.get(rank.ordinal()).add(entry);
        }
    }

    /** {@return combien de travaux attendent} */
    public int waiting() {
        return queues.stream().mapToInt(Deque::size).sum() + arriving.size();
    }

    /**
     * Le travail d'un tick : une étape au moins, puis d'autres tant qu'il reste du temps.
     *
     * @param budget     le temps à ne pas dépasser, en nanosecondes ; 0 pour tout faire
     * @param climbAfter les tours d'attente au bout desquels un travail monte d'un rang ; 0 pour jamais
     */
    public void run(long budget, int climbAfter) {
        if (running) {
            throw new IllegalStateException("a work cannot run the budget it is in");
        }
        if (waiting() == 0) {
            return;
        }
        running = true;
        round++;
        List<Deque<Entry>> aside = new ArrayList<>();
        queues.forEach(queue -> aside.add(new ArrayDeque<>()));
        try {
            long start = nanos.getAsLong();
            boolean worked = false;
            int rank;
            while ((rank = first()) >= 0 && !(worked && budget > 0 && nanos.getAsLong() - start >= budget)) {
                Entry entry = queues.get(rank).poll();
                Step step = step(entry);
                if (step == Step.LATER) {
                    aside.get(rank).add(entry);
                    continue;
                }
                worked = true;
                if (step == Step.MORE) {
                    entry.entered = round;
                    queues.get(entry.rank.ordinal()).add(entry);
                } else if (step == Step.NEXT) {
                    entry.entered = round;
                    arriving.add(entry);
                }
            }
        } finally {
            running = false;
            for (int i = 0; i < queues.size(); i++) {
                while (!aside.get(i).isEmpty()) {
                    queues.get(i).addFirst(aside.get(i).pollLast());
                }
            }
            arriving.forEach(entry -> queues.get(entry.rank.ordinal()).add(entry));
            arriving.clear();
        }
        if (climbAfter > 0) {
            climb(climbAfter);
        }
    }

    private Step step(Entry entry) {
        try {
            return entry.work.step();
        } catch (RuntimeException e) {
            onFailure.accept(entry.rank, e);
            return Step.DONE;
        }
    }

    private int first() {
        for (int i = 0; i < queues.size(); i++) {
            if (!queues.get(i).isEmpty()) {
                return i;
            }
        }
        return -1;
    }

    /** Du haut vers le bas : personne ne monte de deux rangs dans le même tour. */
    private void climb(int after) {
        for (int i = 1; i < queues.size(); i++) {
            Deque<Entry> queue = queues.get(i);
            while (!queue.isEmpty() && queue.peek().entered + after <= round) {
                Entry entry = queue.poll();
                entry.entered = round;
                queues.get(i - 1).add(entry);
            }
        }
    }
}
