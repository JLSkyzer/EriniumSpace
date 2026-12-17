package fr.eriniumgroup.space.core.legacy.view;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.List;
import org.junit.jupiter.api.Test;

class SkyViewTest {
    private final Body star = new Body(Id.parse("t:star"), "s", BodyType.STAR, null, null, 1000, 1, 1, 1, null, null,
            0xffffff, 0xffffff);
    private final Body planet = new Body(Id.parse("t:planet"), "p", BodyType.PLANET, star.id(),
            new OrbitElements(100_000, 0, 0, 0, 0, 0, 100), 500, 1, 10, 1, null, null, 0x3366ff, 0x33aa33);
    private final Universe universe = Universe.of(List.of(star, planet)).universe();

    @Test
    void sortsFarToNearWithAngularSizeAndLighting() {
        List<SkyView.Apparent> seen = SkyView.of(universe, new SpacePos(101_000, 0, 0), 0);
        assertEquals("s", seen.get(0).body().name());
        SkyView.Apparent p = seen.get(1);
        assertEquals(new Vec3d(-1, 0, 0), p.direction());
        assertEquals(1000, p.distance());
        assertEquals(Math.PI / 6, p.angularRadius(), 1e-9);
        assertEquals(new Vec3d(-1, 0, 0), p.towardStar());
        assertEquals(Vec3d.ZERO, seen.get(0).towardStar());
    }

    @Test
    void insideABodyFillsAHemisphereAtMost() {
        List<SkyView.Apparent> seen = SkyView.of(universe, new SpacePos(100_100, 0, 0), 0);
        assertEquals(Math.PI / 2, seen.get(1).angularRadius(), 1e-9);
    }

    @Test
    void lowOrbitStaysAroundItsBody() {
        Anchor anchor = Anchor.lowOrbit(planet, 1);
        for (double t : new double[] {0, 33, 1e6}) {
            assertEquals(1250, anchor.position(universe, t).distanceTo(universe.positionOf(planet.id(), t)), 2);
        }
    }

    @Test
    void meshIsAUnitSphereWoundOutward() {
        BodyMesh mesh = BodyMesh.of(planet, 3);
        assertEquals(642 * 3, mesh.positions.length);
        assertEquals(1280 * 3, mesh.triangles.length);
        for (int i = 0; i < mesh.triangles.length; i += 3) {
            Vec3d a = vertex(mesh, mesh.triangles[i]);
            Vec3d b = vertex(mesh, mesh.triangles[i + 1]).minus(a);
            Vec3d c = vertex(mesh, mesh.triangles[i + 2]).minus(a);
            assertEquals(1, a.length(), 1e-6);
            double outward = (b.y() * c.z() - b.z() * c.y()) * a.x() + (b.z() * c.x() - b.x() * c.z()) * a.y()
                    + (b.x() * c.y() - b.y() * c.x()) * a.z();
            assertTrue(outward > 0, "triangle " + i / 3 + " faces inward");
        }
        for (float channel : mesh.colors) {
            assertTrue(channel >= 0 && channel <= 1);
        }
        assertArrayEquals(mesh.colors, BodyMesh.of(planet, 3).colors, "same body, same surface");
    }

    private static Vec3d vertex(BodyMesh mesh, int index) {
        return new Vec3d(mesh.positions[index * 3], mesh.positions[index * 3 + 1], mesh.positions[index * 3 + 2]);
    }
}
