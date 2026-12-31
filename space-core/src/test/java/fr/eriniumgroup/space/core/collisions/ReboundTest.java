package fr.eriniumgroup.space.core.collisions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import org.junit.jupiter.api.Test;

class ReboundTest {
    private static final Vec3d UP = new Vec3d(0, 1, 0);

    private static void near(Vec3d expected, Vec3d actual) {
        assertEquals(0, expected.minus(actual).length(), 1e-9, () -> expected + " != " + actual);
    }

    @Test
    void momentumAndEnergyAreKept() {
        Vec3d first = new Vec3d(3, -10, 1);
        Vec3d second = new Vec3d(-1, 4, 0);
        Rebound after = Rebound.of(first, 2, second, 6, UP, 1);
        near(first.scale(2).plus(second.scale(6)), after.first().scale(2).plus(after.second().scale(6)));
        assertEquals(first.dot(first) * 2 + second.dot(second) * 6,
                after.first().dot(after.first()) * 2 + after.second().dot(after.second()) * 6, 1e-9);
        assertEquals(14, after.first().minus(after.second()).dot(UP), 1e-9, "they part as fast as they met");
        assertEquals(3, after.first().x(), "nothing along the surface");
    }

    @Test
    void aWallDoesNotMove() {
        Rebound after = Rebound.of(new Vec3d(5, -10, 0), 1000, Vec3d.ZERO, Double.POSITIVE_INFINITY, UP, 0.5);
        near(new Vec3d(5, 5, 0), after.first());
        near(Vec3d.ZERO, after.second());
        assertEquals(15_000, after.impulse(), 1e-6);
        Rebound other = Rebound.of(Vec3d.ZERO, Double.POSITIVE_INFINITY, new Vec3d(0, 10, 0), 1, UP, 0);
        near(Vec3d.ZERO, other.first());
        near(Vec3d.ZERO, other.second());
    }

    @Test
    void whatIsPartingIsLeftAlone() {
        Vec3d away = new Vec3d(0, 3, 0);
        Rebound after = Rebound.of(away, 1, Vec3d.ZERO, 1, UP, 1);
        assertEquals(away, after.first());
        assertEquals(0, after.impulse());
    }

    @Test
    void energyIsThatOfTheMeeting() {
        assertEquals(0.5 * 1.5 * 100, Rebound.energy(2, 6, 10), 1e-9);
        assertEquals(0.5 * 2 * 100, Rebound.energy(2, Double.POSITIVE_INFINITY, 10), 1e-9);
        assertEquals(0.5 * 2 * 100, Rebound.energy(Double.POSITIVE_INFINITY, 2, 10), 1e-9);
    }
}
