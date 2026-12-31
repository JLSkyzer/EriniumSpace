package fr.eriniumgroup.space.core.spatial;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Random;
import org.junit.jupiter.api.Test;

class OcclusionTest {
    private static final Id SYSTEM = Id.parse("t:s");
    private static final SpacePos CENTRE = new SpacePos(SYSTEM, 150_000_000_000L, 12, -7_000_000_000L, 0.25, 0.5, 0.1);

    private static SpacePos from(double x, double y, double z) {
        return CENTRE.plus(new Vec3d(x, y, z));
    }

    @Test
    void aBodyBetweenBlocks() {
        assertTrue(Occlusion.blocked(from(-1e7, 0, 0), from(1e7, 0, 0), CENTRE, 1e6));
        assertTrue(Occlusion.blocked(from(-1e12, 0, 9e5), from(1e7, 0, 9e5), CENTRE, 1e6));
        assertTrue(Occlusion.blocked(from(1e7, 0, 9e5), from(-1e12, 0, 9e5), CENTRE, 1e6), "both ways");
        assertTrue(Occlusion.blocked(from(-10, 0, 0), from(10, 0, 0), CENTRE, 1e6), "both ends inside");
        assertTrue(Occlusion.blocked(from(5, 0, 0), from(5, 0, 0), CENTRE, 1e6), "one place inside");
        assertTrue(Occlusion.blocked(from(5, 0, 0), from(1e9, 0, 0), CENTRE, Double.POSITIVE_INFINITY), "endless");
    }

    @Test
    void aBodyBehindDoesNot() {
        assertTrue(Occlusion.blocked(from(-1e7, 0, 0), from(2e6, 0, 0), CENTRE, 1e6), "in front");
        assertFalse(Occlusion.blocked(from(-1e7, 0, 0), from(-2e6, 0, 0), CENTRE, 1e6), "behind the target");
        assertFalse(Occlusion.blocked(from(2e6, 0, 0), from(1e12, 0, 0), CENTRE, 1e6), "behind the observer");
        assertFalse(Occlusion.blocked(from(-1e7, 2e6, 0), from(1e7, 2e6, 0), CENTRE, 1e6), "aside");
        SpacePos elsewhere = SpacePos.origin(Id.parse("t:other"));
        assertFalse(Occlusion.blocked(from(-1e7, 0, 0), from(1e7, 0, 0), elsewhere, 1e30), "of another system");
        assertFalse(Occlusion.blocked(from(-1e7, 0, 0), elsewhere, CENTRE, 1e6), "no line goes to another system");
    }

    @Test
    void grazingIsNotBlocked() {
        assertTrue(Occlusion.blocked(from(-1e7, 1e6 - 1, 0), from(1e7, 1e6 - 1, 0), CENTRE, 1e6), "a metre lower");
        assertFalse(Occlusion.blocked(from(-1e7, 1e6, 0), from(1e7, 1e6, 0), CENTRE, 1e6));
        assertFalse(Occlusion.blocked(from(-1e7, 0, 0), from(1e7, 0, 0), CENTRE, 0), "a point hides nothing");
        assertThrows(IllegalArgumentException.class, () -> Occlusion.blocked(CENTRE, CENTRE, CENTRE, -1));
        assertThrows(IllegalArgumentException.class, () -> Occlusion.blocked(CENTRE, CENTRE, CENTRE, Double.NaN));
    }

    /** L'arrondi de la place d'une antenne posée au sol ne doit jamais lui cacher son zénith. */
    @Test
    void anAntennaOnTheGroundSeesTheSkyNotThePlanet() {
        Random random = new Random(9);
        for (int i = 0; i < 20_000; i++) {
            double radius = Math.pow(10, 1 + 8 * random.nextDouble());
            Vec3d up = Vectors.direction(
                    new Vec3d(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()));
            Vec3d aside = Vectors.direction(Vectors.cross(up, new Vec3d(0.3, 0.8, -0.5)));
            double range = radius * Math.pow(10, 6 * random.nextDouble());
            SpacePos antenna = CENTRE.plus(up.scale(radius));
            SpacePos zenith = antenna.plus(up.scale(range));
            assertFalse(Occlusion.blocked(antenna, zenith, CENTRE, radius), "zenith, radius " + radius);
            assertFalse(Occlusion.blocked(zenith, antenna, CENTRE, radius), "seen from above, radius " + radius);
            double angle = Math.toRadians(10);
            SpacePos below = antenna.plus(aside.scale(range * Math.cos(angle)))
                    .plus(up.scale(-range * Math.sin(angle)));
            assertTrue(Occlusion.blocked(antenna, below, CENTRE, radius), "10 degrees down, radius " + radius);
        }
    }
}
