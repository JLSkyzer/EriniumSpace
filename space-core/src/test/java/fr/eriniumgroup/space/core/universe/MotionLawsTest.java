package fr.eriniumgroup.space.core.universe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.IntToDoubleFunction;
import java.util.function.ToDoubleFunction;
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

    @Test
    void linearMovesAtConstantSpeed() {
        Motion line = Motion.linear(new Vec3d(10, 20, 30), new Vec3d(1, -2, 0.5), 100);
        assertEquals(Motion.LINEAR, line.type());
        // Les axes sont ceux du système : que le repère tourne n'y change rien.
        Quat quarter = Quat.axisAngle(new Vec3d(0, 1, 0), Math.PI / 2);
        Pose ship = new Pose(STILL.position(), quarter, new Vec3d(5, 0, 0), new Vec3d(0, 1, 0));
        Anchor anchor = new Anchor(SHIP, line);
        Pose first = motions.at(anchor, at(100, ship));
        assertEquals(0, first.position().distanceTo(new SpacePos(SYSTEM, 110, 20, 30)), 1e-12);
        Pose later = motions.at(anchor, at(104, ship));
        assertEquals(0, later.position().distanceTo(new SpacePos(SYSTEM, 114, 12, 32)), 1e-12);
        assertEquals(new Vec3d(6, -2, 0.5), later.velocity(), "added to that of what it is around");
        assertEquals(Quat.IDENTITY, later.orientation());
        Pose before = motions.at(anchor, at(90, ship));
        assertEquals(0, before.position().distanceTo(new SpacePos(SYSTEM, 100, 40, 25)), 1e-12,
                "before, it was further back on its line");
        assertNull(motions.at(new Anchor(Ref.body(SYSTEM), line), at(0, ship)), "no such frame");
        assertThrows(IllegalArgumentException.class, () -> Motion.linear(new Vec3d(Double.NaN, 0, 0), Vec3d.ZERO, 0));
        assertThrows(IllegalArgumentException.class,
                () -> Motion.linear(Vec3d.ZERO, new Vec3d(0, Double.POSITIVE_INFINITY, 0), 0));
        assertThrows(IllegalArgumentException.class, () -> Motion.linear(Vec3d.ZERO, Vec3d.ZERO, Double.NaN));
    }

    @Test
    void linearRoundTripsThroughItsJson() {
        Motion line = Motion.linear(new Vec3d(1.5, -2e15, 0.1), new Vec3d(3e8, 1e-9, -7), 1.25e9);
        assertEquals(Motion.LINEAR, line.type());
        assertEquals(line, motions.current(new Motion(Motion.LINEAR, line.params(), 0)));
        assertEquals(Motion.linear(new Vec3d(0, 4, 0), new Vec3d(0, 0, 2), 0),
                motions.current(new Motion(Motion.LINEAR, "{\"vz\":2, \"y\":4}", 0)), "what is absent is zero");
        assertThrows(IllegalArgumentException.class,
                () -> motions.current(new Motion(Motion.LINEAR, "{\"speed\":2}", 0)));
    }

    private MotionType law(Motion motion) {
        MotionType law = motions.type(motion.type()).orElse(null);
        assertNotNull(law, "no law for " + motion.type());
        return law;
    }

    /** Des orbites de toutes sortes, jusqu'aux plus étirées, et leur plus courte et plus longue distance. */
    private static List<OrbitElements> orbits() {
        List<OrbitElements> orbits = new ArrayList<>();
        for (double axis : new double[] {3, 1e7, 1.5e11, 1e15}) {
            for (double eccentricity : new double[] {0, 1e-9, 0.3, 0.97, 0.999999, 1 - 1e-12, Math.nextDown(1.0)}) {
                orbits.add(new OrbitElements(axis, eccentricity, 1.1, 2.2, 3.3, 0.4, 5_400));
            }
        }
        return orbits;
    }

    private static List<double[]> flybys() {
        List<double[]> flybys = new ArrayList<>();
        for (double axis : new double[] {1e-7, 3, 1e9, 1e15}) {
            for (double eccentricity : new double[] {Math.nextUp(1.0), 1 + 1e-12, 1.000001, 1.5, 40, 1e11}) {
                // Plus loin, une position ne sait plus se dire.
                if (axis * eccentricity < 1e17) {
                    flybys.add(new double[] {axis, eccentricity});
                }
            }
        }
        return flybys;
    }

    /** Les instants où une borne se joue : tout un tour, et le plus près du passage au périastre. */
    private static double instant(int i, double period, double anomaly, double motion) {
        double periapsis = -anomaly / motion;
        double side = i % 2 == 0 ? 1 : -1;
        return i < 500 ? periapsis + side * period * Math.pow(10, -i / 25.0) : periapsis + period * (i - 500) / 500.0;
    }

    @Test
    void maxSpeedBoundsTheRealSpeed() {
        for (OrbitElements orbit : orbits()) {
            Motion motion = Motion.kepler(orbit);
            double most = law(motion).maxSpeed(motion);
            double turn = 2 * Math.PI / orbit.period();
            double expected = turn * orbit.semiMajorAxis()
                    * Math.sqrt((1 + orbit.eccentricity()) / (1 - orbit.eccentricity()));
            if (orbit.eccentricity() < 0.99) {
                assertEquals(expected, most, expected * 1e-9, "not wider than needed: " + orbit);
            }
            assertHeld(motion, i -> instant(i, orbit.period(), 0.4, turn), pose -> pose.velocity().length(), 0, most);
        }
        for (double[] e : flybys()) {
            Motion motion = Motion.hyperbolic(e[0], e[1], 0.5, 1.5, 2.5, -7, 1e-3);
            double most = law(motion).maxSpeed(motion);
            assertTrue(most < Double.POSITIVE_INFINITY, "known: " + motion);
            assertHeld(motion, i -> instant(i, 5_400, -7, 1e-3), pose -> pose.velocity().length(), 0, most);
        }
        Motion line = Motion.linear(new Vec3d(1, 2, 3), new Vec3d(3, 4, 0), 7);
        assertEquals(5, law(line).maxSpeed(line), 1e-9);
        assertHeld(line, i -> i * 37.3, pose -> pose.velocity().length(), 0, law(line).maxSpeed(line));
        assertEquals(0, law(Motion.still()).maxSpeed(Motion.fixed(1, 2, 3)), "next to its frame it does not move");
        assertEquals(Double.POSITIVE_INFINITY, new Drift().maxSpeed(Motion.still()), "a mod that says nothing");
    }

    @Test
    void distanceHoldsTheRealDistance() {
        for (OrbitElements orbit : orbits()) {
            Motion motion = Motion.kepler(orbit);
            MotionType.DistanceRange range = law(motion).distance(motion);
            double axis = orbit.semiMajorAxis();
            assertEquals(axis * (1 + orbit.eccentricity()), range.max(), axis * 1e-9 + 1e-9, "apoapsis of " + orbit);
            assertEquals(axis * (1 - orbit.eccentricity()), range.min(), axis * 1e-9 + 1e-9, "periapsis of " + orbit);
            double turn = 2 * Math.PI / orbit.period();
            assertHeld(motion, i -> instant(i, orbit.period(), 0.4, turn), MotionLawsTest::away, range.min(),
                    range.max());
        }
        for (double[] e : flybys()) {
            Motion motion = Motion.hyperbolic(e[0], e[1], 0.5, 1.5, 2.5, -7, 1e-3);
            MotionType.DistanceRange range = law(motion).distance(motion);
            assertEquals(e[0] * (e[1] - 1), range.min(), e[0] * e[1] * 1e-9 + 1e-9, "periapsis of " + motion);
            assertEquals(Double.POSITIVE_INFINITY, range.max());
            assertHeld(motion, i -> instant(i, 5_400, -7, 1e-3), MotionLawsTest::away, range.min(), range.max());
        }
        // Une ligne qui passe à 5 m, vue de très loin des deux côtés, et une chose arrêtée.
        Vec3d along = new Vec3d(2.0 / 3, -2.0 / 3, 1.0 / 3);
        Vec3d aside = new Vec3d(3, 3, 0).scale(5 / Math.sqrt(18));
        Motion line = Motion.linear(aside.plus(along.scale(-1e9)), along.scale(1e3), 0);
        MotionType.DistanceRange passing = law(line).distance(line);
        assertEquals(5, passing.min(), 1e-5);
        assertEquals(Double.POSITIVE_INFINITY, passing.max());
        assertHeld(line, i -> 1e6 + (i - 500) * 1e-5, MotionLawsTest::away, passing.min(), passing.max());
        Motion stopped = Motion.linear(new Vec3d(3, 4, 0), Vec3d.ZERO, 0);
        assertEquals(5, law(stopped).distance(stopped).min(), 1e-9);
        Motion crawling = Motion.linear(new Vec3d(3, 4, 0), new Vec3d(0, 1e-200, 0), 0);
        assertEquals(3, law(crawling).distance(crawling).min(), 1e-9, "however slow, the line is the same");

        // Ce qui est fixe tourne avec son repère, dont l'orientation n'est unitaire qu'à l'arrondi près.
        for (double size : new double[] {0, 1e-3, 1, 1e9, 1e15}) {
            Motion fixed = Motion.fixed(size * 0.6, 0, -size * 0.8);
            MotionType.DistanceRange range = law(fixed).distance(fixed);
            assertEquals(size, range.min(), size * 1e-9 + 1e-9);
            assertEquals(size, range.max(), size * 1e-9 + 1e-9);
            for (int i = 0; i < 1_000; i++) {
                double wrong = 1 + (i % 3 - 1) * 4.5e-13;
                Quat q = Quat.axisAngle(new Vec3d(i % 7 - 3, 1, i % 5 - 2), i * 0.01);
                Quat turn = new Quat(q.x() * wrong, q.y() * wrong, q.z() * wrong, q.w() * wrong);
                Pose ship = new Pose(STILL.position(), turn, Vec3d.ZERO, Vec3d.ZERO);
                double away = away(motions.at(new Anchor(SHIP, fixed), at(i, ship)));
                assertTrue(away >= range.min() && away <= range.max(), size + " m: " + away + " out of " + range);
            }
        }
        assertEquals(MotionType.DistanceRange.ANY, new Drift().distance(Motion.still()), "a mod that says nothing");
        assertThrows(IllegalArgumentException.class, () -> new MotionType.DistanceRange(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> new MotionType.DistanceRange(2, 1));
        assertThrows(IllegalArgumentException.class, () -> new MotionType.DistanceRange(0, Double.NaN));
    }

    private static double away(Pose pose) {
        return pose.position().distanceTo(STILL.position());
    }

    /** Mille instants, et jamais un de dehors, fût-ce d'un arrondi. */
    private void assertHeld(Motion motion, IntToDoubleFunction instants, ToDoubleFunction<Pose> measure, double least,
            double most) {
        Function<MotionContext, Pose> law = motions.compile(new Anchor(SHIP, motion));
        for (int i = 0; i < 1_000; i++) {
            double time = instants.applyAsDouble(i);
            double value = measure.applyAsDouble(law.apply(at(time, STILL)));
            assertTrue(value >= least && value <= most,
                    () -> value + " out of " + least + " to " + most + " at " + time + ": " + motion);
        }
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
