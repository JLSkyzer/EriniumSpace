package fr.eriniumgroup.space.core.spatial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import org.junit.jupiter.api.Test;

class SectorKeyTest {
    private static final Ref MOON = Ref.body(Id.parse("t:moon"));

    private static SectorKey at(double x, double y, double z) {
        return SectorKey.of(MOON, new Vec3d(x, y, z), 1024);
    }

    @Test
    void aPlaceIsInOneSector() {
        assertEquals(new SectorKey(MOON, 0, 0, 0), at(0, 1023.9, 512));
        assertEquals(new SectorKey(MOON, -1, 1, 0), at(-0.1, 1024, 1), "no wider sector around zero");
        assertEquals(new SectorKey(MOON, -2, 0, 0), at(-1024.5, 0, 0));
        assertEquals(new SectorKey(MOON, 976_562_500_000_000L, 0, 0), at(1e18, 0, 0));
    }

    @Test
    void itsMiddleIsInside() {
        SectorKey key = new SectorKey(MOON, -5, 0, 12);
        assertEquals(new Vec3d(-4608, 512, 12800), key.centre(1024));
        assertEquals(key, SectorKey.of(MOON, key.centre(1024), 1024));
    }

    @Test
    void whatIsNotAPlaceIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> at(Double.NaN, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> at(0, Double.POSITIVE_INFINITY, 0));
        assertThrows(IllegalArgumentException.class, () -> SectorKey.of(MOON, Vec3d.ZERO, 0));
    }
}
