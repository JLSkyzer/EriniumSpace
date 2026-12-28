package fr.eriniumgroup.space.core.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * The layers that together say what a place is like, applied by rising priority, then by identifier. A layer that fails
 * costs only its own say.
 */
public final class EnvironmentChain {
    /** A layer with what orders it, read once: a layer that changes its mind does not reorder a chain. */
    private record Step(Id id, int priority, EnvironmentLayer layer) {
    }

    private final List<Step> steps;
    private final Predicate<? super Id> disabled;
    private final BiConsumer<? super Id, ? super Throwable> onError;

    /**
     * Orders the layers.
     *
     * @param layers   the layers, in any order
     * @param disabled tells the layers to skip, asked at every sample
     * @param onError  told which layer failed and how
     */
    public EnvironmentChain(Collection<? extends EnvironmentLayer> layers, Predicate<? super Id> disabled,
            BiConsumer<? super Id, ? super Throwable> onError) {
        this.steps = layers.stream().map(layer -> new Step(layer.id(), layer.priority(), layer))
                .sorted(Comparator.comparingInt(Step::priority).thenComparing(Step::id)).toList();
        this.disabled = Objects.requireNonNull(disabled, "disabled");
        this.onError = Objects.requireNonNull(onError, "onError");
    }

    /** Told what each layer of a sample did. */
    @FunctionalInterface
    public interface Trace {
        /**
         * A layer answered: it was not disabled and did not fail. Both fields are to be read only.
         *
         * @param layer  its identifier
         * @param before what was said before it
         * @param after  what is said with it
         */
        void applied(Id layer, EnvironmentField before, EnvironmentField after);
    }

    /**
     * {@return what the layers say about this place} A new field each time.
     *
     * @param query the place
     * @param trace told what each layer did, in the order they apply
     */
    public EnvironmentField sample(EnvironmentQuery query, Trace trace) {
        EnvironmentField result = new EnvironmentField();
        for (Step step : steps) {
            if (disabled.test(step.id())) {
                continue;
            }
            EnvironmentField work = result.copy();
            try {
                step.layer().apply(query, work);
            } catch (RuntimeException | LinkageError error) {
                // LinkageError: a mod compiled against another version.
                onError.accept(step.id(), error);
                continue;
            }
            EnvironmentField before = result;
            result = before.merge(work.finite());
            trace.applied(step.id(), before, result);
        }
        return result;
    }

    /**
     * {@return what the layers say about this place} A new field each time.
     *
     * @param query the place
     */
    public EnvironmentField sample(EnvironmentQuery query) {
        return sample(query, (layer, before, after) -> {
        });
    }
}
