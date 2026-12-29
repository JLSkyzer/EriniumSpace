package fr.eriniumgroup.space.example;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.api.environment.Hazard;
import fr.eriniumgroup.space.example.common.Warnings;
import org.junit.jupiter.api.Test;

/** What the example tells an exposed player, without a game. */
class WarningsTest {
    private static final double FLOOR = 0.001;

    @Test
    void theBackgroundOfAnAirlessMoonIsNotAnnounced() {
        assertFalse(Warnings.worthTelling(Hazard.RADIATION, 0.00001, FLOOR));
    }

    @Test
    void radiationFromTheFloorUpIsAnnounced() {
        assertTrue(Warnings.worthTelling(Hazard.RADIATION, FLOOR, FLOOR));
        assertTrue(Warnings.worthTelling(Hazard.RADIATION, 3.6, FLOOR));
    }

    @Test
    void theFloorOnlyConcernsRadiation() {
        assertTrue(Warnings.worthTelling(Hazard.VACUUM, 0.00001, FLOOR));
    }

    @Test
    void noDangerIsNeverAnnounced() {
        assertFalse(Warnings.worthTelling(Hazard.HEAT, 0, FLOOR));
        assertFalse(Warnings.worthTelling(Hazard.RADIATION, 0, 0));
    }
}
