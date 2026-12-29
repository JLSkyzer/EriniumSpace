package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Objects;
import java.util.UUID;

/**
 * Un événement daté, tel qu'il est gardé.
 *
 * @param end           {@link Double#POSITIVE_INFINITY} s'il dure jusqu'à ce qu'on l'arrête
 * @param anchor        sa place, {@code null} s'il n'en a pas
 * @param state         ce qui en a été annoncé : un événement dont l'heure est passée reste tel quel jusqu'au prochain
 *                      tour
 * @param depth         son rang dans un enchaînement, zéro pour un événement que rien n'a entraîné
 * @param unconditional demandé sans tenir compte des conditions de son type
 * @param startedMillis la date réelle de son début, zéro s'il n'a pas commencé devant le moteur
 * @param endedMillis   la date réelle de sa fin, zéro de même
 */
public record SpaceEventImpl(UUID id, Id type, double start, double end, Anchor anchor, Blob data,
        State state, int depth, boolean unconditional, long startedMillis, long endedMillis) {

    public enum State {
        SCHEDULED, ACTIVE, ENDED
    }

    public SpaceEventImpl {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(state, "state");
        if (!Double.isFinite(start)) {
            throw new IllegalArgumentException("an event starts at a finite time, not " + start);
        }
        if (!(end >= start)) {
            throw new IllegalArgumentException("an event cannot end before it starts");
        }
        if (depth < 0) {
            throw new IllegalArgumentException("a depth cannot be negative, got " + depth);
        }
    }

    public SpaceEventImpl(UUID id, Id type, double start, double end, Anchor anchor, Blob data, State state) {
        this(id, type, start, end, anchor, data, state, 0, false, 0, 0);
    }

    /** {@return cet événement, à ce rang d'un enchaînement et soumis ou non aux conditions} */
    public SpaceEventImpl linked(int rank, boolean withoutConditions) {
        return new SpaceEventImpl(id, type, start, end, anchor, data, state, rank, withoutConditions, startedMillis,
                endedMillis);
    }

    public SpaceEventImpl withState(State other) {
        return new SpaceEventImpl(id, type, start, end, anchor, data, other, depth, unconditional, startedMillis,
                endedMillis);
    }

    public SpaceEventImpl withData(Blob other) {
        return new SpaceEventImpl(id, type, start, end, anchor, other, state, depth, unconditional, startedMillis,
                endedMillis);
    }

    SpaceEventImpl withEnd(double time) {
        return new SpaceEventImpl(id, type, start, time, anchor, data, state, depth, unconditional, startedMillis,
                endedMillis);
    }

    SpaceEventImpl startedOn(long millis) {
        return new SpaceEventImpl(id, type, start, end, anchor, data, State.ACTIVE, depth, unconditional, millis, 0);
    }

    SpaceEventImpl endedOn(long millis) {
        return new SpaceEventImpl(id, type, start, end, anchor, data, State.ENDED, depth, unconditional,
                startedMillis, millis);
    }

    SpaceEventImpl endedAt(double time) {
        return new SpaceEventImpl(id, type, start, time, anchor, data, State.ENDED, depth, unconditional,
                startedMillis, endedMillis);
    }
}
