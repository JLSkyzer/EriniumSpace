package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Objects;
import java.util.UUID;

/**
 * Un événement daté, tel qu'il est gardé.
 *
 * @param end    {@link Double#POSITIVE_INFINITY} s'il dure jusqu'à ce qu'on l'arrête
 * @param anchor sa place, {@code null} s'il n'en a pas
 * @param state  ce qui en a été annoncé : un événement dont l'heure est passée reste tel quel jusqu'au prochain tour
 */
public record SpaceEventImpl(UUID id, Id type, double start, double end, Anchor anchor, Blob data,
        State state) {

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
    }

    public SpaceEventImpl withState(State other) {
        return new SpaceEventImpl(id, type, start, end, anchor, data, other);
    }

    public SpaceEventImpl withData(Blob other) {
        return new SpaceEventImpl(id, type, start, end, anchor, other, state);
    }

    SpaceEventImpl endedAt(double time) {
        return new SpaceEventImpl(id, type, start, time, anchor, data, State.ENDED);
    }
}
