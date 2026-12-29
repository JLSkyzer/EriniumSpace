package fr.eriniumgroup.space.example;

import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.example.common.Motes;
import org.junit.jupiter.api.Test;

/** Whether the specks of dust can be seen at all: they are what shows that a craft moves. */
class MotesTest {
    /** Radians of one pixel on a 720 pixel high picture with a field of view of 70 degrees. */
    private static final double PIXEL = 2 * Math.tan(Math.toRadians(35)) / 720;
    private static final double RANGE = 120;

    @Test
    void mostOfTheFieldIsWiderThanTwoPixels() {
        // Most of the specks of a sphere are in its outer quarter.
        for (double distance = 5; distance <= 0.75 * RANGE; distance += 5) {
            assertTrue(2 * Motes.angle(distance) >= 2 * PIXEL, "too small at " + distance);
        }
    }

    @Test
    void itFadesOutWithoutVanishingEarly() {
        assertTrue(Motes.light(0.75 * RANGE, RANGE) >= 0.25);
        assertTrue(Motes.light(RANGE, RANGE) == 0);
    }
}
