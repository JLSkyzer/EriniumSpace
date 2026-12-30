package fr.eriniumgroup.space.core.registration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import java.util.List;
import org.junit.jupiter.api.Test;

class RegistryTest {
    @Test
    void theSameIdTwiceNamesBothMods() {
        Registry<String> registry = new Registry<>("vessel type");
        Id ship = Id.parse("a:ship");
        registry.add(ship, "first", "engine");
        assertFalse(registry.declaredByOtherThan("engine"));
        IllegalStateException refused =
                assertThrows(IllegalStateException.class, () -> registry.add(ship, "second", "other"));
        assertTrue(refused.getMessage().contains("engine") && refused.getMessage().contains("other")
                && refused.getMessage().contains("a:ship"), refused.getMessage());
        registry.add(Id.parse("a:boat"), "third", "other");
        assertEquals(List.of("first", "third"), registry.all());
        assertEquals("first", registry.get(ship).orElseThrow());
        assertTrue(registry.declaredByOtherThan("engine"));
    }

    @Test
    void aReplacementWinsWhoeverComesFirst() {
        Registry<String> registry = new Registry<>("vessel type");
        Id ship = Id.parse("a:ship");
        registry.add(ship, "declared", "engine");
        assertTrue(registry.add(ship, "replaced", "other", true));
        assertEquals("replaced", registry.get(ship).orElseThrow());
        Id boat = Id.parse("a:boat");
        assertTrue(registry.add(boat, "early", "other", true));
        assertFalse(registry.add(boat, "declared", "engine", false));
        assertEquals("early", registry.get(boat).orElseThrow());
        assertTrue(registry.add(boat, "later", "third", true));
        assertEquals(List.of("replaced", "later"), registry.all());
    }
}
