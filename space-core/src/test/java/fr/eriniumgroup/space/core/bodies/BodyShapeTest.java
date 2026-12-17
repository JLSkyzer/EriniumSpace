package fr.eriniumgroup.space.core.bodies;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import org.junit.jupiter.api.Test;

class BodyShapeTest {
    private static final Id MOON = new Id("test", "moon");
    private static final Id WORLD = new Id("test", "moon_world");

    @Test
    void surfaceMustBeEnteredBelowItsExit() {
        assertThrows(IllegalArgumentException.class,
                () -> Surface.builder(Surface.MAIN, WORLD).heights(320, 320).build());
        assertThrows(IllegalStateException.class, () -> Surface.builder(Surface.MAIN, WORLD).build());
    }

    @Test
    void rebuildingABodyGivesAnEqualOne() {
        Body body = Body.builder(MOON).name(Label.literal("Moon")).type(Body.MOON).radius(1_000).gravity(1.6)
                .surface(Surface.builder(Surface.MAIN, WORLD).heights(300, 400).arrival(10, -10).build())
                .component(new Id("test", "rings"), "{\"count\":2}").build();
        assertEquals(body, body.toBuilder().build());
        assertEquals(StarSystem.DEFAULT, body.system());
        assertThrows(IllegalArgumentException.class, () -> Body.builder(MOON).build());
        assertThrows(IllegalArgumentException.class, () -> Body.builder(MOON).radius(1).parent(MOON).build());
    }
}
