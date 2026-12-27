package fr.eriniumgroup.space.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AtmosphereProfileTest {
    private static final Id OXYGEN = Id.parse("t:oxygen");
    private static final Id NITROGEN = Id.parse("t:nitrogen");
    private static final double P0 = 101.325;
    private static final double H = 8500;

    private static AtmosphereProfile air(double ceiling) {
        return new AtmosphereProfile(P0, H, ceiling, Map.of(OXYGEN, 0.21, NITROGEN, 0.78), 288);
    }

    @Test
    void pressureFollowsTheScaleHeight() {
        AtmosphereProfile air = air(Double.POSITIVE_INFINITY);
        assertEquals(P0, air.pressureAt(0), 1e-12);
        assertEquals(P0 / Math.E, air.pressureAt(H), 1e-9);
        assertEquals(P0 / (Math.E * Math.E), air.pressureAt(2 * H), 1e-9);
        assertEquals(P0, air.pressureAt(-100), 1e-12, "below the surface");
        assertEquals(P0, air.pressureAt(Double.NaN), 1e-12, "unknown altitude");
    }

    @Test
    void pressureIsZeroAboveTheCeiling() {
        AtmosphereProfile air = air(40_000);
        assertTrue(air.pressureAt(40_000) > 0, "the ceiling itself still has air");
        assertEquals(0, air.pressureAt(40_000.1), 0);
        assertEquals(0, air.pressureAt(Double.POSITIVE_INFINITY), 0);
        assertEquals(0, AtmosphereProfile.NONE.pressureAt(0), 0);
        assertTrue(air(40_000).pressureAt(0) > 0);
    }

    @Test
    void oxygenIsBreathableOnlyAboveTheThreshold() {
        AtmosphereProfile air = air(Double.POSITIVE_INFINITY);
        assertEquals(0.21 * P0, air.partialKpa(OXYGEN, 0), 1e-9);
        assertTrue(air.breathable(OXYGEN, 10, 0));
        assertTrue(air.breathable(OXYGEN, air.partialKpa(OXYGEN, 0), 0), "the threshold itself is enough");
        assertTrue(air.breathable(OXYGEN, 10, 6000));
        assertFalse(air.breathable(OXYGEN, 10, 7000));
        assertFalse(air.breathable(Id.parse("t:absent"), 0, 0), "a gas that is not there is never breathed");
        assertFalse(air.breathable(OXYGEN, Double.NaN, 0));
    }

    @Test
    void anImpossibleAtmosphereIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new AtmosphereProfile(-1, H, 1, Map.of(), 288));
        assertThrows(IllegalArgumentException.class, () -> new AtmosphereProfile(Double.NaN, H, 1, Map.of(), 288));
        assertThrows(IllegalArgumentException.class, () -> new AtmosphereProfile(P0, 0, 1, Map.of(), 288));
        assertThrows(IllegalArgumentException.class,
                () -> new AtmosphereProfile(P0, Double.POSITIVE_INFINITY, 1, Map.of(), 288));
        assertThrows(IllegalArgumentException.class, () -> new AtmosphereProfile(P0, H, -1, Map.of(), 288));
        assertThrows(IllegalArgumentException.class, () -> new AtmosphereProfile(P0, H, Double.NaN, Map.of(), 288));
        assertThrows(IllegalArgumentException.class, () -> new AtmosphereProfile(P0, H, 1, Map.of(OXYGEN, 1.5), 288));
        assertThrows(IllegalArgumentException.class, () -> new AtmosphereProfile(P0, H, 1, Map.of(OXYGEN, -0.1), 288));
        assertThrows(IllegalArgumentException.class,
                () -> new AtmosphereProfile(P0, H, 1, Map.of(OXYGEN, 0.6, NITROGEN, 0.6), 288));
        assertThrows(IllegalArgumentException.class, () -> new AtmosphereProfile(P0, H, 1, Map.of(), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new AtmosphereProfile(P0, H, 1, Map.of(), Double.POSITIVE_INFINITY));
    }

    @Test
    void theCompositionIsCopiedWithoutItsEmptyShares() {
        Map<Id, Double> shares = new LinkedHashMap<>(Map.of(OXYGEN, 1.0, NITROGEN, 0.0));
        AtmosphereProfile air = new AtmosphereProfile(P0, H, Double.POSITIVE_INFINITY, shares, Double.NaN);
        shares.clear();
        assertEquals(Map.of(OXYGEN, 1.0), air.composition());
        assertThrows(UnsupportedOperationException.class, () -> air.composition().put(NITROGEN, 1.0));
    }
}
