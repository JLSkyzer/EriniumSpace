package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.api.event.CollisionEvent;
import fr.eriniumgroup.space.core.Id;
import java.util.Optional;

/**
 * Says what happens when two things of space meet. Without any rule, nothing does: they go through each other. Declared
 * with {@code RegisterSpaceEvent.collisionRule}.
 *
 * <pre>{@code
 * public Optional<CollisionResponse> respond(CollisionEvent meeting) {
 *     return meeting.involves(MY_WALL) ? Optional.of(CollisionResponse.bounce(0.5)) : Optional.empty();
 * }
 * }</pre>
 *
 * <p>The rules are asked from the greatest priority to the smallest, after the listeners of {@link CollisionEvent}, and
 * the first one that answers is obeyed: {@link CollisionResponse#pass()} is an answer too. A rule may itself change the
 * world, remove one of the two things included: the others are then not asked. A rule that throws is logged once a minute
 * and gives no answer.
 *
 * <p>A meeting nobody could see is told some time after it took place. When something else has decided since where one of the
 * two goes ({@code CollisionEvent.late()}), the answer does not undo it.
 */
public interface CollisionRule {

    /** {@return its name} */
    Id id();

    /** {@return its rank: the greatest is asked first; at the same rank, in the order of the names} */
    int priority();

    /**
     * {@return what to do, empty to let the next rule say}
     *
     * @param event the meeting, that no listener has cancelled
     */
    Optional<CollisionResponse> respond(CollisionEvent event);
}
