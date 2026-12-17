package fr.eriniumgroup.space.core.orbits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import org.junit.jupiter.api.Test;

class OrbitsTest {
    private static final OrbitElements CIRCLE = new OrbitElements(1000, 0, 0, 0, 0, 0, 100);

    private static void assertVec(Vec3d expected, Vec3d actual, double tolerance) {
        assertEquals(0, expected.minus(actual).length(), tolerance, () -> expected + " != " + actual);
    }

    @Test
    void circularOrbitQuarters() {
        assertVec(new Vec3d(1000, 0, 0), Orbits.positionAt(CIRCLE, 0), 1e-6);
        assertVec(new Vec3d(0, 0, 1000), Orbits.positionAt(CIRCLE, 25), 1e-6);
        assertVec(new Vec3d(-1000, 0, 0), Orbits.positionAt(CIRCLE, 50), 1e-6);
    }

    @Test
    void eccentricOrbitPeriapsisAndApoapsis() {
        OrbitElements e = new OrbitElements(1000, 0.5, 0, 0, 0, 0, 100);
        assertEquals(500, Orbits.positionAt(e, 0).length(), 1e-6);
        assertEquals(1500, Orbits.positionAt(e, 50).length(), 1e-6);
    }

    @Test
    void isPeriodicAndWorksBeforeEpoch() {
        OrbitElements e = new OrbitElements(1000, 0.3, 0.4, 1.0, 2.0, 0.7, 100);
        assertVec(Orbits.positionAt(e, 12), Orbits.positionAt(e, 112), 1e-6);
        assertVec(Orbits.positionAt(e, 12), Orbits.positionAt(e, -88), 1e-6);
    }

    @Test
    void inclinationLeavesTheReferencePlane() {
        OrbitElements e = new OrbitElements(1000, 0, Math.PI / 2, 0, 0, 0, 100);
        assertVec(new Vec3d(0, 1000, 0), Orbits.positionAt(e, 25), 1e-6);
    }

    @Test
    void velocityMatchesFiniteDifference() {
        OrbitElements e = new OrbitElements(1000, 0.4, 0.3, 0.5, 0.6, 0.2, 100);
        double h = 1e-4;
        Vec3d expected = Orbits.positionAt(e, 33 + h).minus(Orbits.positionAt(e, 33 - h)).scale(1 / (2 * h));
        assertVec(expected, Orbits.velocityAt(e, 33), expected.length() * 1e-3);
    }

    @Test
    void highEccentricityAndFarDatesStayFinite() {
        OrbitElements e = new OrbitElements(1000, 0.99, 0.1, 0.2, 0.3, 0.001, 100);
        for (double t : new double[] {0, 1e-3, 49.999, 50, 99.999, 1e12, -1e12}) {
            Vec3d p = Orbits.positionAt(e, t);
            assertTrue(p.isFinite(), "t=" + t);
            assertTrue(p.length() >= 10 - 1e-6 && p.length() <= 1990 + 1e-6, "t=" + t + " r=" + p.length());
        }
    }

    @Test
    void rejectsImpossibleElements() {
        assertThrows(IllegalArgumentException.class, () -> new OrbitElements(0, 0, 0, 0, 0, 0, 100));
        assertThrows(IllegalArgumentException.class, () -> new OrbitElements(10, 1, 0, 0, 0, 0, 100));
        assertThrows(IllegalArgumentException.class, () -> new OrbitElements(10, -0.1, 0, 0, 0, 0, 100));
        assertThrows(IllegalArgumentException.class, () -> new OrbitElements(10, 0, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new OrbitElements(10, 0, Double.NaN, 0, 0, 0, 100));
    }
}
