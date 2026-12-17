package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import java.util.UUID;

/**
 * Un événement daté.
 *
 * @param anchor où il se voit ou se visite ; {@code null} s'il touche tout le système
 */
public record SpaceEvent(UUID id, Id type, double start, double end, Anchor anchor) {

    public enum State {
        SCHEDULED, ACTIVE, ENDED
    }

    public SpaceEvent {
        if (!(end >= start)) {
            throw new IllegalArgumentException("an event cannot end before it starts");
        }
    }

    public State stateAt(double time) {
        return time < start ? State.SCHEDULED : time < end ? State.ACTIVE : State.ENDED;
    }
}
