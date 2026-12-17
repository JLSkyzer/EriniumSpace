package fr.eriniumgroup.space.core.legacy.coordinates;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class SpacePosTest {
    @Test
    void relativeToKeepsPrecisionFarFromOrigin() {
        SpacePos a = new SpacePos(9_000_000_000_000L, -5, 7);
        SpacePos b = a.plus(new Vec3d(3, 0, -4));
        assertEquals(new Vec3d(3, 0, -4), b.relativeTo(a));
        assertEquals(5.0, a.distanceTo(b));
    }

    @Test
    void plusRoundsToNearestBlock() {
        assertEquals(new SpacePos(1, -1, 0), SpacePos.ORIGIN.plus(new Vec3d(0.6, -0.6, 0.4)));
    }

    @Test
    void overflowIsReportedNotWrapped() {
        assertThrows(ArithmeticException.class, () -> new SpacePos(Long.MAX_VALUE, 0, 0).plus(new Vec3d(1, 0, 0)));
        assertThrows(ArithmeticException.class, () -> SpacePos.ORIGIN.plus(new Vec3d(1e19, 0, 0)));
        assertThrows(ArithmeticException.class, () -> SpacePos.ORIGIN.plus(new Vec3d(Double.NaN, 0, 0)));
    }
}
