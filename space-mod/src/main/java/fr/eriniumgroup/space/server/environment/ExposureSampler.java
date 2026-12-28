package fr.eriniumgroup.space.server.environment;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Un tour de relevés étalé : tous les {@code interval} ticks la liste est refaite, et au plus {@code budget} sont
 * relevés par tick. Plus nombreux que cela, ils sont relevés moins souvent : un tour ne commence qu'après le précédent.
 */
public final class ExposureSampler<T> {
    private final Deque<T> pending = new ArrayDeque<>();
    private long started = Long.MIN_VALUE / 2;

    /** {@return combien ont été relevés à ce tick} */
    public int run(long now, int interval, int budget, Supplier<? extends Collection<? extends T>> everyone,
            Consumer<? super T> one) {
        if (pending.isEmpty()) {
            if (now - started < interval) {
                return 0;
            }
            started = now;
            pending.addAll(everyone.get());
        }
        int done = 0;
        while (done < budget && !pending.isEmpty()) {
            one.accept(pending.poll());
            done++;
        }
        return done;
    }

    /** Oublie ceux du tour en cours qui ne doivent plus être relevés. */
    public void removeIf(Predicate<? super T> gone) {
        pending.removeIf(gone);
    }

    /** {@return combien du tour en cours répondent à ceci} */
    public long count(Predicate<? super T> wanted) {
        return pending.stream().filter(wanted).count();
    }
}
