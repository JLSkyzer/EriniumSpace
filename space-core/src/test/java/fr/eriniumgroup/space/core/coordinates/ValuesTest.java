package fr.eriniumgroup.space.core.coordinates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import org.junit.jupiter.api.Test;

class ValuesTest {
    private static final Id ALPHA = new Id("test", "alpha");
    private static final Id BETA = new Id("test", "beta");

    @Test
    void positionsOfDifferentSystemsDoNotCompare() {
        SpacePos here = SpacePos.origin(ALPHA);
        assertThrows(IllegalArgumentException.class, () -> here.relativeTo(SpacePos.origin(BETA)));
        assertThrows(IllegalArgumentException.class, () -> here.distanceTo(SpacePos.origin(BETA)));
        assertEquals(new SpacePos(ALPHA, 5, 0, 0), here.towards(new SpacePos(ALPHA, 10, 0, 0), 0.5));
        assertThrows(ArithmeticException.class, () -> new SpacePos(ALPHA, Long.MAX_VALUE, 0, 0).plus(new Vec3d(1, 0, 0)));
    }

    @Test
    void smallMovesAddUp() {
        SpacePos position = SpacePos.origin(ALPHA);
        for (int i = 0; i < 100; i++) {
            position = position.plus(new Vec3d(0.01, -0.01, 0.4));
        }
        assertVec(new Vec3d(1, -1, 40), position.relativeTo(SpacePos.origin(ALPHA)));
        assertEquals(-2, SpacePos.origin(ALPHA).plus(new Vec3d(-1.25, 0, 0)).x());
        assertEquals(0.75, SpacePos.origin(ALPHA).plus(new Vec3d(-1.25, 0, 0)).dx(), 1e-12);
        // Une fraction infime sous zéro ne doit pas devenir 1.
        assertEquals(0, SpacePos.origin(ALPHA).plus(new Vec3d(-1e-20, 0, 0)).dx(), 1e-12);
        assertEquals(SpacePos.origin(ALPHA), new SpacePos(ALPHA, 0, 0, 0, -0.0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new SpacePos(ALPHA, 0, 0, 0, 1, 0, 0));
        assertThrows(ArithmeticException.class, () -> SpacePos.origin(ALPHA).plus(new Vec3d(Double.NaN, 0, 0)));
    }

    @Test
    void vectorsMultiply() {
        Vec3d a = new Vec3d(1, 2, 3);
        Vec3d b = new Vec3d(-4, 5, 7);
        assertEquals(27, a.dot(b));
        assertEquals(27, b.dot(a));
        assertEquals(new Vec3d(-1, -19, 13), a.cross(b));
        assertEquals(new Vec3d(1, 19, -13), b.cross(a));
        assertEquals(new Vec3d(0, 0, 1), new Vec3d(1, 0, 0).cross(new Vec3d(0, 1, 0)), "right-handed");
    }

    @Test
    void quaternionsRotateAndCompose() {
        Quat quarter = Quat.axisAngle(new Vec3d(0, 1, 0), Math.PI / 2);
        assertVec(new Vec3d(0, 0, -1), quarter.rotate(new Vec3d(1, 0, 0)));
        assertVec(new Vec3d(-1, 0, 0), quarter.multiply(quarter).rotate(new Vec3d(1, 0, 0)));
        assertVec(new Vec3d(1, 0, 0), quarter.conjugate().multiply(quarter).rotate(new Vec3d(1, 0, 0)));
        assertVec(quarter.rotate(new Vec3d(1, 0, 0)),
                Quat.IDENTITY.slerp(quarter.multiply(quarter), 0.5).rotate(new Vec3d(1, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> new Quat(0, 0, 0, 0));
        assertEquals(quarter, new Quat(quarter.x(), quarter.y(), quarter.z(), quarter.w()));
    }

    @Test
    void boxesIncludeTheirBounds() {
        Box box = Box.between(10, 5, 10, 0, 0, 0);
        assertTrue(box.contains(10, 5, 10));
        assertFalse(box.contains(11, 5, 10));
        assertTrue(box.intersects(new Box(10, 5, 10, 20, 20, 20)));
        assertFalse(box.intersects(new Box(11, 0, 0, 20, 20, 20)));
        assertThrows(IllegalArgumentException.class, () -> new Box(1, 0, 0, 0, 0, 0));
    }

    private static void assertVec(Vec3d expected, Vec3d actual) {
        assertEquals(0, expected.minus(actual).length(), 1e-9, () -> "expected " + expected + " but was " + actual);
    }
}
