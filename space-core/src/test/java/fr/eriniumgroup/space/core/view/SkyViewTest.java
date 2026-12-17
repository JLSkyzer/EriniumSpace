package fr.eriniumgroup.space.core.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.universe.Universes;
import java.util.List;
import org.junit.jupiter.api.Test;

class SkyViewTest {
    private static final Id HERE = Id.parse("t:here");
    private static final Id FAR = Id.parse("t:far");

    private static Body.Builder body(String id, Id system, double x) {
        return Body.builder(Id.parse(id)).system(system).radius(500).motion(Motion.fixed(x, 0, 0));
    }

    private final Universe universe = Universes.of(
            List.of(StarSystem.builder(HERE).build(),
                    StarSystem.builder(FAR).position(new GalacticPos(0, 0, 3)).build()),
            List.of(body("t:sun", HERE, 0).luminosity(1).build(), body("t:planet", HERE, 100_000).build(),
                    body("t:other_sun", FAR, 0).luminosity(2).build(), body("t:other_planet", FAR, 10).build()),
            new Motions()).universe();

    @Test
    void showsItsSystemFarToNearAndEveryLight() {
        SkyView.Sky sky = SkyView.of(universe, Pose.at(new SpacePos(HERE, 101_000, 0, 0)), 0);
        assertEquals(List.of("t:sun", "t:planet"), sky.bodies().stream().map(a -> a.body().id().toString()).toList());
        SkyView.Apparent planet = sky.bodies().get(1);
        assertEquals(new Vec3d(-1, 0, 0), planet.direction());
        assertEquals(1000, planet.distance());
        assertEquals(Math.PI / 6, planet.angularRadius(), 1e-9);
        assertEquals(new Vec3d(-1, 0, 0), planet.towardLight());
        assertEquals(Vec3d.ZERO, sky.bodies().get(0).towardLight());

        assertEquals(2, sky.lights().size());
        SkyView.Apparent distant = sky.lights().get(1);
        assertEquals("t:other_sun", distant.body().id().toString(), "the near sun is the brighter one");
        assertEquals(1, distant.direction().z(), 1e-9);
        assertEquals(3 * 9.4607304725808e15, distant.distance(), 1e3);
    }

    @Test
    void insideABodyFillsAHemisphereAtMost() {
        SkyView.Sky sky = SkyView.of(universe, Pose.at(new SpacePos(HERE, 100_100, 0, 0)), 0);
        assertEquals(Math.PI / 2, sky.bodies().get(1).angularRadius(), 1e-9);
    }
}
