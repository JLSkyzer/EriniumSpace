package fr.eriniumgroup.space.core.meteors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MeteorPhysicsTest {
    private static final double DT = 0.05;

    private static Trajectory.State fly(Vec3d position, Vec3d velocity, double gravity, double density, double mass,
            int steps) {
        Trajectory.State state = new Trajectory.State(position, velocity);
        for (int i = 0; i < steps; i++) {
            state = Trajectory.step(state.position(), state.velocity(), gravity, density, 1, mass, DT);
        }
        return state;
    }

    @Test
    void aBodyFallsAlongAParabolaWithoutAir() {
        Trajectory.State state = fly(new Vec3d(0, 500, 0), new Vec3d(10, 0, -4), 9.81, 0, 100, 100);
        assertEquals(50, state.position().x(), 1e-9);
        assertEquals(-20, state.position().z(), 1e-9);
        // Semi-implicite : l'écart à la parabole exacte vaut g·dt·t/2.
        assertEquals(500 - 9.81 * 25 / 2, state.position().y(), 9.81 * DT * 5 / 2 + 1e-6);
        assertEquals(-9.81 * 5, state.velocity().y(), 1e-9);
        assertEquals(10, state.velocity().x(), 1e-9);
    }

    @Test
    void dragSlowsTheBodyInAThickAir() {
        Trajectory.State vacuum = fly(Vec3d.ZERO, new Vec3d(100, 0, 0), 0, 0, 100, 40);
        Trajectory.State thin = fly(Vec3d.ZERO, new Vec3d(100, 0, 0), 0, 1.2, 100, 40);
        Trajectory.State thick = fly(Vec3d.ZERO, new Vec3d(100, 0, 0), 0, 60, 100, 40);
        assertEquals(100, vacuum.velocity().x(), 1e-9);
        assertTrue(thin.velocity().x() < 90, "thin air does not slow: " + thin.velocity());
        assertTrue(thick.velocity().x() < thin.velocity().x() / 4, "thick air is not thicker: " + thick.velocity());
        assertTrue(thick.velocity().x() > 0, "drag turned the body back: " + thick.velocity());
        assertTrue(thick.position().x() < thin.position().x() && thin.position().x() < vacuum.position().x());
    }

    @Test
    void aHeavierBodyIsSlowedLess() {
        Trajectory.State light = fly(Vec3d.ZERO, new Vec3d(100, 0, 0), 0, 1.2, 10, 40);
        Trajectory.State heavy = fly(Vec3d.ZERO, new Vec3d(100, 0, 0), 0, 1.2, 1000, 40);
        assertTrue(heavy.velocity().x() > light.velocity().x() * 2);
    }

    @Test
    void trajectoryNeverNaN() {
        double[] values = {0, -1, 1e-300, 1, 1e12, 1e308, -1e308, Double.MIN_VALUE};
        for (double speed : values) {
            for (double density : values) {
                for (double mass : values) {
                    Trajectory.State state = Trajectory.step(new Vec3d(speed, speed, 0), new Vec3d(speed, -speed, speed),
                            9.81, density, 1, mass, DT);
                    assertTrue(state.position().isFinite() && state.velocity().isFinite(),
                            "speed " + speed + ", density " + density + ", mass " + mass + ": " + state);
                }
            }
        }
    }

    @Test
    void ablationNeverGoesNegative() {
        assertEquals(100, Ablation.massAfter(100, 200, 0, 1, 1e-4, DT), 0, "nothing burns in vacuum");
        double burnt = Ablation.massAfter(100, 200, 1.2, 1, 2e-5, 1);
        assertTrue(burnt < 100 && burnt > 0, "no mass lost: " + burnt);
        assertEquals(0, Ablation.massAfter(1, 1e6, 100, 10, 1, 10), 0);
        assertEquals(0, Ablation.massAfter(0, 100, 1.2, 1, 2e-5, 1), 0);
        assertTrue(Ablation.massAfter(100, 1e308, 1e308, 1e308, 1e308, 1) >= 0);
    }

    @Test
    void aFastBodyNeverBurnsMoreThanItsSpeedCanPayFor() {
        // 40 kg à 540 m/s : même freiné jusqu'à l'arrêt, il lui reste exp(-2e-5 × 540² / 2) de sa masse.
        double least = 40 * Math.exp(-2e-5 * 540 * 540 / 2);
        double mass = 40;
        double speed = 540;
        for (int tick = 0; tick < 2000; tick++) {
            double next = speed / (1 + 0.5 * 1.2 * 0.8 / mass * speed * DT);
            mass = Ablation.massAfter(mass, speed, 1.2, 0.8, 2e-5, DT);
            speed = next;
        }
        assertTrue(mass >= least - 1e-9 && mass < 40, "left " + mass + " kg, at least " + least);
    }

    private static List<String> cells(CraterShape shape) {
        List<String> cells = new ArrayList<>();
        int reach = shape.reach();
        for (int y = -reach; y <= reach; y++) {
            for (int x = -reach; x <= reach; x++) {
                for (int z = -reach; z <= reach; z++) {
                    if (shape.digs(x, y, z)) {
                        cells.add(x + " " + y + " " + z);
                    }
                }
            }
        }
        return cells;
    }

    @Test
    void aBiggerEnergyMakesABiggerCrater() {
        CraterShape small = CraterShape.of(1e6, 1.5, 0.04, 32, 7);
        CraterShape big = CraterShape.of(5e7, 1.5, 0.04, 32, 7);
        CraterShape hard = CraterShape.of(5e7, 50, 0.04, 32, 7);
        assertTrue(small.radius() >= 2 && big.radius() > small.radius() * 2, small + " / " + big);
        assertTrue(big.depth() > small.depth() && big.ejecta() > small.ejecta(), small + " / " + big);
        assertTrue(hard.radius() < big.radius() / 2, "a hard ground is dug as much: " + hard + " / " + big);
        assertTrue(cells(big).size() > 4 * cells(small).size(), cells(big).size() + " / " + cells(small).size());
        assertTrue(cells(small).contains("0 0 0") && cells(small).contains("0 -1 0"), "the centre is not dug");
        assertEquals(32, CraterShape.of(1e30, 1.5, 0.04, 32, 7).radius(), 0, "the radius is not capped");
        assertTrue(cells(CraterShape.of(0, 1.5, 0.04, 32, 7)).isEmpty(), "no energy still digs");
    }

    @Test
    void theCraterIsDeterministicForASeed() {
        CraterShape first = CraterShape.of(2e7, 1.5, 0.04, 32, 42);
        CraterShape again = CraterShape.of(2e7, 1.5, 0.04, 32, 42);
        CraterShape other = CraterShape.of(2e7, 1.5, 0.04, 32, 43);
        assertEquals(first, again);
        assertEquals(cells(first), cells(again));
        assertEquals(rim(first), rim(again));
        assertNotEquals(cells(first), cells(other));
        assertEquals(first.ejecta(), first.rim().size());
        for (int[] at : first.rim()) {
            double distance = Math.hypot(at[0], at[1]);
            assertTrue(distance > first.radius() && distance <= first.reach(), "the rim is at " + distance);
        }
    }

    private static List<String> rim(CraterShape shape) {
        return shape.rim().stream().map(at -> at[0] + " " + at[1]).toList();
    }
}
