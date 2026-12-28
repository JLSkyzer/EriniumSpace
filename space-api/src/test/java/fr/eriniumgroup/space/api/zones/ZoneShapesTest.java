package fr.eriniumgroup.space.api.zones;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import org.junit.jupiter.api.Test;

class ZoneShapesTest {

    @Test
    void sphereAndBoxContainTheirInteriorOnly() {
        ZoneShape sphere = ZoneShapes.sphere(10);
        assertTrue(sphere.contains(Vec3d.ZERO));
        assertTrue(sphere.contains(new Vec3d(10, 0, 0)), "the surface belongs to it");
        assertTrue(sphere.contains(new Vec3d(5, 5, 5)));
        assertFalse(sphere.contains(new Vec3d(10.001, 0, 0)));
        assertFalse(sphere.contains(new Vec3d(6, 6, 6)), "a corner of the enclosing cube");
        assertEquals(10, sphere.boundingRadius());

        ZoneShape box = ZoneShapes.box(new Vec3d(-1, 0, -2), new Vec3d(3, 4, 2));
        assertTrue(box.contains(Vec3d.ZERO));
        assertTrue(box.contains(new Vec3d(3, 4, 2)), "the corners belong to it");
        assertTrue(box.contains(new Vec3d(-1, 0, -2)));
        assertFalse(box.contains(new Vec3d(3.001, 1, 0)));
        assertFalse(box.contains(new Vec3d(0, -0.001, 0)));
        assertFalse(box.contains(new Vec3d(0, 1, 2.001)));
        // Le coin le plus loin de la place : (3, 4, ±2).
        assertEquals(Math.sqrt(29), box.boundingRadius(), 1e-9);

        ZoneShape centered = ZoneShapes.box(2, 4, 6);
        assertTrue(centered.contains(new Vec3d(1, -2, 3)));
        assertFalse(centered.contains(new Vec3d(1.5, 0, 0)));
    }

    @Test
    void theParametersAreReadBack() {
        for (ZoneShape shape : new ZoneShape[] {ZoneShapes.sphere(2.5),
                ZoneShapes.box(new Vec3d(-1, -2, -3), new Vec3d(4, 5, 6))}) {
            ZoneShape.Factory factory = shape.type().equals(ZoneShapes.SPHERE) ? ZoneShapes.spheres()
                    : ZoneShapes.boxes();
            assertEquals(shape.type(), factory.type());
            assertEquals(shape, factory.read(shape.params()), shape.params());
        }
    }

    @Test
    void brokenParametersAreRefused() {
        for (String bad : new String[] {"", "[]", "{}", "{\"radius\":0}", "{\"radius\":-1}", "{\"radius\":\"big\"}",
                "{\"radius\":1,\"raduis\":2}"}) {
            assertThrows(IllegalArgumentException.class, () -> ZoneShapes.spheres().read(bad), bad);
        }
        for (String bad : new String[] {"{}", "{\"min\":[0,0,0]}", "{\"min\":[0,0],\"max\":[1,1,1]}",
                "{\"min\":[2,0,0],\"max\":[1,1,1]}"}) {
            assertThrows(IllegalArgumentException.class, () -> ZoneShapes.boxes().read(bad), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> ZoneShapes.sphere(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> ZoneShapes.box(-1, 1, 1));
    }
}
