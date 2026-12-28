package fr.eriniumgroup.space.api.spaceevents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventConditionsTest {
    private static final EventCondition YES = context -> true;
    private static final EventCondition NO = context -> false;
    private static final EventCondition BROKEN = context -> {
        throw new IllegalStateException("broken on purpose");
    };

    private final List<RuntimeException> failed = new ArrayList<>();

    private boolean holds(EventCondition... conditions) {
        return EventConditions.holds(List.of(conditions), null, failed::add);
    }

    @Test
    void allOfIsFalseWhenOneIsFalse() {
        assertTrue(holds(EventConditions.allOf(YES, YES)));
        assertFalse(holds(EventConditions.allOf(YES, NO, YES)));
        assertTrue(holds(EventConditions.allOf()));
        assertFalse(holds(YES, NO));
        assertTrue(holds());
    }

    @Test
    void anyOfNotAndNesting() {
        assertTrue(holds(EventConditions.anyOf(NO, YES)));
        assertFalse(holds(EventConditions.anyOf(NO, NO)));
        assertFalse(holds(EventConditions.anyOf()));
        assertTrue(holds(EventConditions.not(NO)));
        assertTrue(holds(EventConditions.allOf(EventConditions.not(EventConditions.anyOf(NO, NO)),
                EventConditions.anyOf(EventConditions.allOf(YES, NO), YES))));
    }

    @Test
    void aThrowingConditionIsFalse() {
        assertFalse(holds(BROKEN));
        assertFalse(holds(EventConditions.not(BROKEN)), "une condition qui lève reste fausse sous not");
        assertEquals(2, failed.size());
    }
}
