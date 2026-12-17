package fr.eriniumgroup.space.core.universe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class MotionLawsTest {
    private static final Ref SHIP = new Ref(Ref.VESSEL, "ship");
    private static final Id SYSTEM = Id.parse("t:s");

    private final Motions motions = new Motions();

    /** Un contexte où seul {@code SHIP} a une place : tournée d'un quart de tour et en mouvement. */
    private static MotionContext at(double time, Pose ship) {
        return new MotionContext() {
            @Override
            public double time() {
                return time;
            }

            @Override
            public MotionContext at(double other) {
                return MotionLawsTest.at(other, ship);
            }

            @Override
            public Optional<Pose> poseOf(Ref ref) {
                return ref.equals(SHIP) ? Optional.of(ship) : Optional.empty();
            }

            @Override
            public Optional<Pose> poseOf(Destination destination) {
                return Optional.empty();
            }
        };
    }

    private static final Pose STILL = Pose.at(new SpacePos(SYSTEM, 100, 0, 0));

    @Test
    void whatIsFixedToAVehicleTurnsWithIt() {
        Quat quarter = Quat.axisAngle(new Vec3d(0, 1, 0), Math.PI / 2);
        Pose ship = new Pose(STILL.position(), quarter, new Vec3d(5, 0, 0), new Vec3d(0, 1, 0));
        Pose pose = motions.at(new Anchor(SHIP, Motion.fixed(0, 0, -10)), at(0, ship));
        // L'avant du véhicule (-Z), tourné d'un quart de tour autour de Y, pointe vers -X.
        assertEquals(0, pose.position().distanceTo(new SpacePos(SYSTEM, 90, 0, 0)), 1e-9);
        assertEquals(quarter, pose.orientation());
        // v = v du véhicule + omega x r, avec r = (-10, 0, 0) et omega = +Y : +10 en z.
        assertEquals(0, pose.velocity().minus(new Vec3d(5, 0, 10)).length(), 1e-9);
        assertEquals(ship.angularVelocity(), pose.angularVelocity());
        assertNull(motions.at(new Anchor(Ref.body(SYSTEM), Motion.still()), at(0, ship)), "no such frame");
    }

    @Test
    void aHyperbolicPassageLeavesForGood() {
        Motion flyby = new Motion(Motion.HYPERBOLIC, "{\"semi_major_axis\":1000,\"eccentricity\":1.5,"
                + "\"mean_anomaly_at_epoch\":0,\"mean_motion\":0.01}");
        Anchor anchor = new Anchor(SHIP, flyby);
        SpacePos focus = STILL.position();
        double start = motions.at(anchor, at(0, STILL)).position().distanceTo(focus);
        assertEquals(500, start, 1e-6, "periapsis is a (e - 1)");
        double later = motions.at(anchor, at(100_000, STILL)).position().distanceTo(focus);
        assertTrue(later > start, "it goes away");
        // L'équation de Kepler hyperbolique est bien résolue : la vitesse est la dérivée de la position.
        for (double time : new double[] {-500, -3, 0, 7, 900}) {
            Pose before = motions.at(anchor, at(time - 0.001, STILL));
            Pose after = motions.at(anchor, at(time + 0.001, STILL));
            Pose here = motions.at(anchor, at(time, STILL));
            Vec3d measured = after.position().relativeTo(before.position()).scale(500);
            assertEquals(0, measured.minus(here.velocity()).length(), 1e-4 * (1 + here.velocity().length()));
        }
        assertThrows(IllegalArgumentException.class, () -> motions.compile(new Anchor(SHIP,
                new Motion(Motion.HYPERBOLIC, "{\"semi_major_axis\":1000,\"eccentricity\":0.5,\"mean_motion\":1}"))));
    }

    @Test
    void builtInParametersAreRewrittenInTheirOneForm() {
        OrbitElements orbit = new OrbitElements(1000, 0, 0, 0, 0, 0, 600);
        assertEquals(Motion.kepler(orbit),
                motions.current(new Motion(Motion.KEPLER, "{\"period\":600, \"semi_major_axis\":1000}", 0)));
        assertEquals(Motion.still(), motions.current(new Motion(Motion.FIXED, "{}", 0)));
        assertEquals(Motion.fixed(1, 0, 0), motions.current(new Motion(Motion.FIXED, "{\"x\":1}", 0)));
        assertThrows(IllegalArgumentException.class,
                () -> motions.current(new Motion(Motion.KEPLER, "{\"period\":600,\"semi_major\":1}", 0)));
        assertThrows(IllegalArgumentException.class, () -> motions.current(new Motion(Motion.KEPLER, "[]", 0)));
    }

    /** Version 2 : le champ {@code speed} s'appelait {@code v}. */
    private static final class Drift implements MotionType {
        @Override
        public Id id() {
            return Id.parse("t:drift");
        }

        @Override
        public int version() {
            return 2;
        }

        @Override
        public String upgrade(String params, int fromVersion) {
            if (params.contains("broken")) {
                throw new IllegalStateException("cannot convert");
            }
            return params.replace("\"v\"", "\"speed\"");
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            return context -> context.poseOf(anchor.around()).orElse(null);
        }
    }

    @Test
    void oldParametersAreConvertedAndNewerOnesAreLeftAlone() {
        motions.register(new Drift());
        Id drift = Id.parse("t:drift");
        assertEquals(new Motion(drift, "{\"speed\":3}"), motions.current(new Motion(drift, "{\"v\":3}", 0)));
        Motion newer = new Motion(drift, "{\"warp\":1}", 3);
        assertEquals(newer, motions.current(newer));
        assertNull(motions.at(new Anchor(SHIP, newer), at(0, STILL)));
        Motion broken = new Motion(drift, "{\"broken\":1}", 1);
        assertEquals(broken, motions.current(broken));
        assertNull(motions.at(new Anchor(SHIP, broken), at(0, STILL)));
        assertThrows(IllegalStateException.class, () -> motions.register(new Drift()));
    }

    @Test
    void aFailingModLawHasNoPositionAndIsReported() {
        StringBuilder seen = new StringBuilder();
        motions.onFailure((id, error) -> seen.append(id));
        motions.register(new MotionType() {
            @Override
            public Id id() {
                return Id.parse("t:boom");
            }

            @Override
            public Function<MotionContext, Pose> read(Anchor anchor) {
                return context -> {
                    throw new IllegalStateException("boom");
                };
            }
        });
        assertNull(motions.at(new Anchor(SHIP, new Motion(Id.parse("t:boom"), "{}")), at(0, STILL)));
        assertEquals("t:boom", seen.toString());
    }
}
