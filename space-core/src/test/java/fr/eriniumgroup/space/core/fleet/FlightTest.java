package fr.eriniumgroup.space.core.fleet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LowOrbit;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.universe.SpaceContext;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FlightTest {
    private static final Id SUN = Id.parse("t:sun");
    private static final Motions MOTIONS = new Motions();
    private static final Body STAR = Body.builder(SUN).type(Body.STAR).radius(1000).sphereOfInfluence(0).build();
    private static final Body PLANET = Body.builder(Id.parse("t:home")).parent(SUN).radius(100)
            .sphereOfInfluence(5000)
            .motion(new Motion(Motion.KEPLER, "{\"semi_major_axis\":100000,\"period\":1000}")).build();
    private static final Universe UNIVERSE = Universes.of(List.of(), List.of(STAR, PLANET), MOTIONS).universe();

    private static FleetVessel vessel(VesselState state) {
        return FleetVessel.create(UUID.randomUUID(), Id.parse("t:ship"), null, Label.literal("Ship"), state, Blob.EMPTY);
    }

    private static final Flight.Legs STRAIGHT = (leg, time, context) -> context.at(leg.arrival()).poseOf(leg.to())
            .map(end -> leg.start().towards(end, leg.progress(time)));

    private static SpaceContext context(double time, SpaceContext.Places places) {
        return new SpaceContext(UNIVERSE, time, places);
    }

    private static final SpaceContext.Places NOWHERE = new SpaceContext.Places() {
        @Override
        public Optional<Pose> ref(Ref ref, MotionContext context) {
            return Optional.empty();
        }

        @Override
        public Optional<Pose> destination(Destination destination, MotionContext context) {
            return destination.type().equals(Destination.ORBIT)
                    ? Optional.ofNullable(MOTIONS.at(Flight.lowOrbit(PLANET), context)) : Optional.empty();
        }
    };

    @Test
    void theLowOrbitTurnsAroundItsBody() {
        for (double time : new double[] {0, 250, 900}) {
            SpacePos planet = UNIVERSE.poseOf(Ref.body(PLANET.id()), time).orElseThrow().position();
            SpacePos at = Flight.pose(vessel(new VesselState.Parked(Destination.orbit(PLANET.id()))),
                    context(time, NOWHERE), MOTIONS, STRAIGHT).orElseThrow().position();
            assertEquals(250, planet.distanceTo(at), 1e-6);
        }
    }

    @Test
    void aBodyWritesItsOwnLowOrbit() {
        Body giant = PLANET.toBuilder().component(LowOrbit.COMPONENT, "{\"radii\":4,\"period\":100}").build();
        Vec3d first = relative(Flight.lowOrbit(giant), 0);
        assertEquals(400, first.length(), 1e-6);
        assertEquals(0, relative(Flight.lowOrbit(giant), 100).minus(first).length(), 1e-6);
        assertTrue(relative(Flight.lowOrbit(giant), 50).minus(first).length() > 1);
        // Ce qui ne s'écrit pas garde l'orbite du moteur.
        assertEquals(LowOrbit.DEFAULT, LowOrbit.of(PLANET));
        LowOrbit usual = LowOrbit.DEFAULT;
        assertEquals(new LowOrbit(4, 100, usual.eccentricity(), usual.inclination(), usual.ascendingNode(),
                usual.argumentOfPeriapsis(), usual.phase()), LowOrbit.of(giant));
        assertEquals(LowOrbit.of(giant), LowOrbit.parse(LowOrbit.of(giant).toJson()));
        assertThrows(IllegalArgumentException.class, () -> LowOrbit.parse("{\"radius\":4}"));
        assertThrows(IllegalArgumentException.class, () -> LowOrbit.parse("{\"radii\":0}"));
    }

    private static Vec3d relative(Anchor anchor, double time) {
        return MOTIONS.at(anchor, context(time, NOWHERE)).position()
                .relativeTo(UNIVERSE.poseOf(Ref.body(PLANET.id()), time).orElseThrow().position());
    }

    @Test
    void driftingKeepsThePlaceWhereTheVesselWasLeft() {
        SpacePos planet = UNIVERSE.poseOf(Ref.body(PLANET.id()), 100).orElseThrow().position();
        SpacePos near = planet.plus(new Vec3d(300, 4, -7));
        Anchor anchor = Flight.drift(UNIVERSE, near, 100);
        assertEquals(Ref.body(PLANET.id()), anchor.around());
        assertEquals(0, MOTIONS.at(anchor, context(100, NOWHERE)).position().distanceTo(near), 1e-6);
        SpacePos far = planet.plus(new Vec3d(0, 90_000, 0));
        Anchor alone = Flight.drift(UNIVERSE, far, 100);
        assertEquals(Ref.system(StarSystem.DEFAULT), alone.around());
        assertEquals(0, MOTIONS.at(alone, context(700, NOWHERE)).position().distanceTo(far), 1e-6);
    }

    @Test
    void aLegGoesWhereItsPlannerSaysAndAnUnreadableOneHasNoPlace() {
        Pose start = Pose.at(SpacePos.origin(StarSystem.DEFAULT));
        VesselState leg = new VesselState.Travelling(Optional.empty(), Destination.orbit(PLANET.id()), 0, 100, start,
                Id.parse("eriniumspace:direct"), "{}", 0);
        SpacePos end = MOTIONS.at(Flight.lowOrbit(PLANET), context(100, NOWHERE)).position();
        assertEquals(0, Flight.pose(vessel(leg), context(100, NOWHERE), MOTIONS, STRAIGHT).orElseThrow()
                .position().distanceTo(end), 1e-6);
        assertFalse(Flight.pose(vessel(leg), context(50, NOWHERE), MOTIONS, (l, t, c) -> Optional.empty())
                .isPresent());
    }

    @Test
    void aVesselAnchoredToItselfThroughAnotherHasNoPlaceInsteadOfLooping() {
        Ref a = Ref.vessel(new UUID(0, 1));
        Ref b = Ref.vessel(new UUID(0, 2));
        SpaceContext.Places loop = new SpaceContext.Places() {
            @Override
            public Optional<Pose> ref(Ref ref, MotionContext context) {
                Ref other = ref.equals(a) ? b : a;
                return Optional.ofNullable(MOTIONS.at(new Anchor(other, Motion.still()), context.at(context.time() + 1)));
            }

            @Override
            public Optional<Pose> destination(Destination destination, MotionContext context) {
                return Optional.empty();
            }
        };
        assertFalse(context(0, loop).poseOf(a).isPresent());
        // La garde ne reste pas levée : une autre question reçoit sa réponse.
        assertTrue(context(0, loop).poseOf(Ref.body(PLANET.id())).isPresent());
    }

    @Test
    void aTripLastsAsLongAsItTakesToMeetTheTarget() {
        SpacePos from = SpacePos.origin(StarSystem.DEFAULT);
        double duration = Flight.duration(from, t -> Optional.of(from.plus(new Vec3d(8000 + 10 * t, 0, 0))),
                (a, b) -> a.distanceTo(b), 0, 100, 30);
        // Rencontre : 100 t = 8000 + 10 t.
        assertEquals(8000.0 / 90, duration, 0.01);
        assertEquals(30, Flight.duration(from, t -> Optional.of(from), (a, b) -> a.distanceTo(b), 0, 100, 30), 1e-9);
    }

    @Test
    void aPlaceOnASurfaceMustBeInItsBoxAndWorld() {
        Surface surface = Surface.builder(Surface.MAIN, Id.parse("minecraft:overworld"))
                .box(Box.between(0, -64, 0, 99, 319, 99)).heights(100, 500).build();
        assertTrue(Flight.holds(surface, new WorldPos(surface.dimension(), new Vec3d(99.9, 100, 0), Quat.IDENTITY)));
        assertFalse(Flight.holds(surface, new WorldPos(surface.dimension(), new Vec3d(100.1, 100, 0), Quat.IDENTITY)));
        assertFalse(Flight.holds(surface,
                new WorldPos(Id.parse("minecraft:the_end"), new Vec3d(5, 100, 5), Quat.IDENTITY)));
    }
}
