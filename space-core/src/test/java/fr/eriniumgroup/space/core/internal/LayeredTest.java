package fr.eriniumgroup.space.core.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LayeredTest {
    private static final Id A = Id.parse("t:a");
    private static final Id B = Id.parse("t:b");

    @Test
    void liveHidesDataWhichHidesCodeAndRemovalHidesAll() {
        Layered<String> layers = new Layered<>();
        layers.declare(A, "code");
        layers.declare(B, "code");
        layers.data(Map.of(A, "data"));
        assertEquals(Map.of(A, "data", B, "code"), layers.view());
        Map<Id, String> before = layers.view();
        assertSame(before, layers.view());
        layers.put(A, "live");
        assertEquals("live", layers.view().get(A));
        assertTrue(layers.remove(A));
        assertFalse(layers.remove(A));
        assertEquals(Map.of(B, "code"), layers.view());
        assertTrue(layers.reset(A));
        assertFalse(layers.reset(A));
        assertEquals("data", layers.view().get(A));
        layers.put(B, "live");
        layers.forgetChanges();
        assertEquals(Map.of(A, "data", B, "code"), layers.view());
    }
}
