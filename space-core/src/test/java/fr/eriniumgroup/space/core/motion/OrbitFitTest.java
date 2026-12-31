package fr.eriniumgroup.space.core.motion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Optional;
import java.util.Random;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class OrbitFitTest {
    private static final Id SYSTEM = Id.parse("t:s");
    private static final Ref STAR = Ref.system(SYSTEM);
    private static final double MU = 3.986e14;
    private static final double R = 7e6;
    private static final double CIRCULAR = Math.sqrt(MU / R);
    private static final double ESCAPE = Math.sqrt(2 * MU / R);

    private final Motions motions = new Motions();

    private static MotionContext at(double time) {
        return new MotionContext() {
            @Override
            public double time() {
                return time;
            }

            @Override
            public MotionContext at(double other) {
                return OrbitFitTest.at(other);
            }

            @Override
            public Optional<Pose> poseOf(Ref ref) {
                return Optional.of(Pose.at(SpacePos.origin(SYSTEM)));
            }

            @Override
            public Optional<Pose> poseOf(Destination destination) {
                return Optional.empty();
            }
        };
    }

    private static Vec3d place(Pose pose) {
        return pose.position().relativeTo(SpacePos.origin(SYSTEM));
    }

    private void assertGivesBack(String name, Id law, Vec3d position, Vec3d velocity, double mu, double time) {
        assertGivesBack(name, law, position, velocity, mu, time, 1e-6, 1e-6);
    }

    /**
     * L'état revient au même instant, puis la chose obéit bien à cette pesanteur.
     *
     * @param aside l'écart de place permis, relatif à la distance
     * @param most  l'écart de vitesse permis, relatif à la vitesse
     */
    private void assertGivesBack(String name, Id law, Vec3d position, Vec3d velocity, double mu, double time,
            double aside, double most) {
        Motion fit = OrbitFit.of(position, velocity, mu, time);
        assertEquals(law, fit.type(), name + ": " + fit);
        Function<MotionContext, Pose> motion = motions.compile(new Anchor(STAR, fit));
        Pose pose = motion.apply(at(time));
        double far = place(pose).minus(position).length() / position.length();
        double off = pose.velocity().minus(velocity).length() / Math.max(velocity.length(), 1e-300);
        assertTrue(far <= aside, name + ": the place is off by " + far);
        assertTrue(off <= most, name + ": the velocity is off by " + off);
        if (!law.equals(Motion.LINEAR)) {
            double r = position.length();
            double step = Math.max(1e-4 * r / velocity.length(), 1e-6 * Math.abs(time));
            if (step * velocity.length() < 1e-2 * r) {
                Vec3d pull = motion.apply(at(time + step)).velocity().minus(motion.apply(at(time - step)).velocity())
                        .scale(1 / (2 * step));
                Vec3d expected = position.scale(-mu / (r * r * r));
                assertEquals(0, pull.minus(expected).length() / expected.length(), 1e-2, name + ": the pull");
            }
        }
    }

    @Test
    void orbitFitGivesBackTheState() {
        for (double time : new double[] {0, 12_345.678, -4e5, 1e9}) {
            String when = " at " + time;
            assertGivesBack("elliptic" + when, Motion.KEPLER, new Vec3d(R, 1e6, -2e6),
                    new Vec3d(-1_000, 3_000, 7_000), MU, time);
            assertGivesBack("hyperbolic" + when, Motion.HYPERBOLIC, new Vec3d(-R, 3e6, 1e6),
                    new Vec3d(9_000, 5_000, -8_000), MU, time);
            assertGivesBack("equatorial" + when, Motion.KEPLER, new Vec3d(R, 0, 2e6),
                    new Vec3d(-500, 0, 8_000), MU, time);
            assertGivesBack("equatorial, backwards" + when, Motion.KEPLER, new Vec3d(R, 0, 2e6),
                    new Vec3d(-500, 0, -8_000), MU, time);
            assertGivesBack("circular" + when, Motion.KEPLER, new Vec3d(0, R, 0),
                    new Vec3d(CIRCULAR * 0.6, 0, -CIRCULAR * 0.8), MU, time);
            assertGivesBack("circular and equatorial" + when, Motion.KEPLER, new Vec3d(-R, 0, 0),
                    new Vec3d(0, 0, CIRCULAR), MU, time);
            assertGivesBack("polar" + when, Motion.KEPLER, new Vec3d(R, 0, 0), new Vec3d(0, 8_500, 0), MU, time);
            assertGivesBack("equatorial flyby" + when, Motion.HYPERBOLIC, new Vec3d(R, 0, 0),
                    new Vec3d(-3_000, 0, 12_000), MU, time);
        }
        // Un tir au ras d'un caillou : la pesanteur n'y change presque rien, la trajectoire est ouverte à l'extrême.
        assertGivesBack("a shot", Motion.HYPERBOLIC, new Vec3d(900, 50, -30), new Vec3d(-9e4, 2e3, 100), 1e3, 5e6);
    }

    /** Partir exactement à la vitesse de libération est ce que ferait un mod : ce n'est ni une chute, ni une erreur. */
    @Test
    void escapeSpeedIsAnOpenPath() {
        for (double factor : new double[] {1, 1 + 1e-15, 1 - 1e-15, 1 + 1e-9, 1 - 1e-9, 1 + 1e-7}) {
            assertGivesBack("escape × " + factor, Motion.HYPERBOLIC, new Vec3d(R, 0, 0),
                    new Vec3d(ESCAPE * 0.3, ESCAPE * 0.5, ESCAPE * Math.sqrt(0.66)).scale(factor), MU, 5e4);
        }
    }

    /** Ce que la javadoc annonce : la vitesse changée d'autant au plus, près de la vitesse de libération. */
    private static double told(double r) {
        return Math.min(Math.max(5e-7, r / 2e15 * 1.03), 0.052) + 1e-7;
    }

    /** À l'échelle d'un système, au-dessus, au-dessous et juste à la vitesse de libération, la pesanteur reste. */
    @Test
    void nearEscapeSpeedGravityNeverVanishes() {
        double sun = 1.327e20;
        Vec3d side = new Vec3d(0.3, 0.5, Math.sqrt(0.66));
        for (double r : new double[] {7e6, 1e9, 1.5e11, 5e12, 1e13, 1e14, 1e15, 1e18}) {
            double escape = Math.sqrt(2 * sun / r);
            for (double off : new double[] {0, 1e-15, 1e-12, 1e-9, 1e-6, 1e-5, 1e-4, 1e-3, 1e-2}) {
                for (double factor : new double[] {1 + off, 1 - off}) {
                    String name = "escape × " + factor + " at " + r + " m";
                    Vec3d position = new Vec3d(r, 0, 0);
                    Vec3d velocity = side.scale(escape * factor);
                    Motion fit = OrbitFit.of(position, velocity, sun, 5e4);
                    assertNotEquals(Motion.LINEAR, fit.type(), name);
                    if (off >= 1e-12 && factor > 1) {
                        assertEquals(Motion.HYPERBOLIC, fit.type(), name);
                    }
                    // La loi d'une orbite fermée étirée plus de dix mille fois est elle-même moins fine.
                    double coarse = fit.type().equals(Motion.KEPLER) && off < 1e-4 ? 2e-5 : 0;
                    assertGivesBack(name, fit.type(), position, velocity, sun, 5e4, Math.max(1e-6, coarse),
                            Math.max(told(r), coarse));
                }
            }
        }
        // Lancée de côté, sa distance après r / v secondes : 1,217 r sur une parabole, 1,414 r sans pesanteur.
        double r = 1.5e11;
        double escape = Math.sqrt(2 * sun / r);
        Motion fit = OrbitFit.of(new Vec3d(r, 0, 0), new Vec3d(0, 0, escape), sun, 0);
        Pose later = motions.compile(new Anchor(STAR, fit)).apply(at(r / escape));
        assertEquals(1.2173, place(later).length() / r, 2e-4);
        assertEquals(Math.sqrt(1 / 1.2173), later.velocity().length() / escape, 2e-4);
    }

    /** Une orbite fermée trop grande pour s'écrire : la trajectoire ouverte d'à côté, tant qu'elle en est proche. */
    @Test
    void aClosedOrbitTooLargeToBeWrittenKeepsItsGravity() {
        double sun = 1.327e20;
        for (double r : new double[] {1.5e11, 1e13, 9.9e13}) {
            for (double axis : new double[] {1.001e15, 3e15, 1e17}) {
                Vec3d velocity = new Vec3d(0, 0.6, 0.8).scale(Math.sqrt(sun * (2 / r - 1 / axis)));
                assertGivesBack("half axis " + axis + " at " + r + " m", Motion.HYPERBOLIC, new Vec3d(r, 0, 0),
                        velocity, sun, 5e4, 1e-6, told(r));
            }
            assertGivesBack("half axis 9e14 at " + r + " m", Motion.KEPLER, new Vec3d(r, 0, 0),
                    new Vec3d(0, 0.6, 0.8).scale(Math.sqrt(sun * (2 / r - 1 / 9e14))), sun, 5e4);
        }
    }

    /** Autour d'un astre léger ou loin de lui, c'est le tour, trop long, qui ne s'écrit pas : la pesanteur reste. */
    @Test
    void aTurnTooLongToBeWrittenKeepsItsGravity() {
        // Une tonne lancée de la Terre à un million de kilomètres, à peine trop lentement pour s'échapper.
        double away = 1e9;
        double leaving = Math.sqrt(2 * MU / away) * (1 - 5e-7);
        Motion launched = OrbitFit.of(new Vec3d(away, 0, 0), new Vec3d(0, 0, leaving), MU, 0);
        assertEquals(Motion.HYPERBOLIC, launched.type());
        Pose later = motions.compile(new Anchor(STAR, launched)).apply(at(away / leaving));
        assertEquals(1.2173, place(later).length() / away, 2e-4, "1.414 without gravity");
        Vec3d side = new Vec3d(0.3, 0.5, Math.sqrt(0.66));
        for (double mu : new double[] {1, 1e7, MU, 4e16}) {
            double longest = Math.min(1e15, Math.cbrt(mu * Math.pow(1e15 / (2 * Math.PI), 2)));
            for (double part : new double[] {1e-7, 1e-6, 1e-5, 1e-3, 0.03, 0.1, 0.18}) {
                double r = part * longest;
                if (part > 0.1 && mu > 1e7) {
                    continue;
                }
                double escape = Math.sqrt(2 * mu / r);
                for (int i = 0; i <= 40; i++) {
                    // De la vitesse de libération à celle, plus lente d'un vingtième au plus, de la plus longue orbite.
                    double off = part / 4 * i / 40;
                    String name = "mu " + mu + " at " + r + " m, " + off + " under escape speed";
                    Vec3d position = new Vec3d(0, r, 0);
                    Vec3d velocity = side.scale(escape * (1 - off));
                    double told = Math.min(Math.max(5e-7, part / 2 * 1.03), 0.052) + 1e-7;
                    assertGivesBack(name, Motion.HYPERBOLIC, position, velocity, mu, 5e4, 1e-6, told);
                }
            }
        }
        // Plus lente encore, l'ouvrir la changerait de plus d'un vingtième.
        double r = 0.5 * Math.cbrt(MU * Math.pow(1e15 / (2 * Math.PI), 2));
        assertGivesBack("too slow to be opened", Motion.LINEAR, new Vec3d(r, 0, 0),
                new Vec3d(0, 0, 0.9 * Math.sqrt(2 * MU / r)), MU, 5);
    }

    @Test
    void anyStateIsGivenBack() {
        Random random = new Random(17);
        int[] laws = new int[2];
        for (int i = 0; i < 5_000; i++) {
            double r = Math.pow(10, 1 + 11 * random.nextDouble());
            double mu = r * Math.pow(10, 1 + 6 * random.nextDouble());
            Vec3d position = random(random, r);
            // Loin de la vitesse de libération et de la chute, où les lois elles-mêmes perdent en finesse.
            double factor = random.nextBoolean() ? 0.05 + 0.9 * random.nextDouble() : 1.01 + 20 * random.nextDouble();
            Vec3d velocity = random(random, factor * Math.sqrt(2 * mu / r));
            double cosine = (position.x() * velocity.x() + position.y() * velocity.y() + position.z() * velocity.z())
                    / position.length() / velocity.length();
            if (Math.abs(cosine) > 0.99) {
                continue;
            }
            double period = 2 * Math.PI * Math.sqrt(r / mu) * r;
            if (period > 1e13 || period < 10) {
                continue;
            }
            boolean open = factor > 1;
            assertGivesBack("state " + i, open ? Motion.HYPERBOLIC : Motion.KEPLER, position, velocity, mu,
                    1e8 * random.nextDouble());
            laws[open ? 1 : 0]++;
        }
        assertTrue(laws[0] > 500 && laws[1] > 500, laws[0] + " closed, " + laws[1] + " open: too few");
    }

    private static Vec3d random(Random random, double length) {
        Vec3d v = new Vec3d(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
        return v.scale(length / v.length());
    }

    @Test
    void aRadialFallBecomesLinear() {
        Vec3d position = new Vec3d(3e6, 4e6, 5e6);
        for (Vec3d velocity : new Vec3d[] {position.scale(-1e-3), position.scale(2e-3), position.scale(-1.0 / 3e9),
                Vec3d.ZERO, position.scale(-1e-3).plus(new Vec3d(1e-6, 0, 0))}) {
            assertGivesBack("falling at " + velocity, Motion.LINEAR, position, velocity, MU, 777);
        }
    }

    @Test
    void whatNoOrbitCanHoldIsLinear() {
        Vec3d position = new Vec3d(R, 0, 0);
        Vec3d velocity = new Vec3d(0, 100, CIRCULAR);
        assertGivesBack("no gravity", Motion.LINEAR, position, velocity, 0, 5);
        assertGivesBack("pushed away", Motion.LINEAR, position, velocity, -MU, 5);
        // Un tour en moins d'une seconde, ou en plus que ce qu'une orbite sait écrire.
        assertGivesBack("too short", Motion.LINEAR, new Vec3d(1, 0, 0), new Vec3d(0, 0, 1e7), 1e14, 5);
        assertGivesBack("too long", Motion.LINEAR, new Vec3d(1e14, 0, 0), new Vec3d(0, 0, 1e-7), 1, 5);
        // Lente, à un cinquième d'année-lumière : l'ouvrir la ferait fuir.
        assertGivesBack("too large", Motion.LINEAR, new Vec3d(2e15, 0, 0), new Vec3d(0, 0, 200), 1.327e20, 5);
        assertGivesBack("too fast to count", Motion.LINEAR, position, new Vec3d(0, 0, 1e200), MU, 5);
        assertEquals(Motion.LINEAR, OrbitFit.of(Vec3d.ZERO, velocity, MU, 5).type(), "at the very centre");
        double nan = Double.NaN;
        assertThrows(IllegalArgumentException.class, () -> OrbitFit.of(new Vec3d(nan, 0, 0), velocity, MU, 0));
        assertThrows(IllegalArgumentException.class, () -> OrbitFit.of(position, new Vec3d(0, nan, 0), MU, 0));
        assertThrows(IllegalArgumentException.class, () -> OrbitFit.of(position, velocity, nan, 0));
        assertThrows(IllegalArgumentException.class, () -> OrbitFit.of(position, velocity, MU, nan));
    }
}
