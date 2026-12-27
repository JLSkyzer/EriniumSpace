package fr.eriniumgroup.space.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ThermalModelTest {
    private static final double SUN_WATTS = 3.828e26;
    private static final double AU = 1.496e11;

    private static double gap(double pressure) {
        return ThermalModel.local(250, 1, pressure) - ThermalModel.local(250, 0, pressure);
    }

    @Test
    void aBodyWithoutAtmosphereHasTheExtremeDayNightGap() {
        assertEquals(375, ThermalModel.local(250, 1, 0), 1e-9);
        assertEquals(125, ThermalModel.local(250, 0, 0), 1e-9);
        assertEquals(250, ThermalModel.local(250, 0.5, 0), 1e-9);
    }

    @Test
    void aThickAtmosphereLevelsTheGap() {
        assertTrue(gap(101.325) > 0, "noon stays warmer than midnight");
        assertTrue(gap(101.325) < gap(0) / 5, "gap under one atmosphere: " + gap(101.325));
        assertTrue(gap(10) < gap(1) && gap(101.325) < gap(10), "the thicker the air the smaller the gap");
        assertEquals(0, gap(Double.POSITIVE_INFINITY), 1e-9);
        assertEquals(250, ThermalModel.local(250, 0.5, 101.325), 1e-9);
    }

    @Test
    void equilibriumFallsWithTheSquareOfTheDistance() {
        double near = ThermalModel.equilibrium(SUN_WATTS, AU, 0.306, 0);
        double far = ThermalModel.equilibrium(SUN_WATTS, 2 * AU, 0.306, 0);
        assertEquals(254, near, 1, "the Earth without greenhouse");
        assertEquals(4, Math.pow(near / far, 4), 1e-9, "the received flux is a quarter at twice the distance");
        assertEquals(near + 33, ThermalModel.equilibrium(SUN_WATTS, AU, 0.306, 33), 1e-9);
    }

    @Test
    void temperaturesAreNeverInfinite() {
        assertEquals(0, ThermalModel.equilibrium(0, AU, 0.3, 33), 0, "no star, no greenhouse");
        assertEquals(0, ThermalModel.equilibrium(SUN_WATTS, AU, 1, 33), 0, "everything reflected");
        assertEquals(ThermalModel.equilibrium(SUN_WATTS, AU, 0, 0), ThermalModel.equilibrium(SUN_WATTS, AU, Double.NaN, -5), 1e-9);
        for (double distance : new double[] {0, -1, Double.NaN, 1e-200}) {
            assertTrue(Double.isNaN(ThermalModel.equilibrium(SUN_WATTS, distance, 0.3, 0)), "distance " + distance);
        }
        for (double luminosity : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertTrue(Double.isNaN(ThermalModel.equilibrium(luminosity, AU, 0.3, 0)), "luminosity " + luminosity);
        }
        assertTrue(Double.isNaN(ThermalModel.local(Double.NaN, 1, 0)));
        assertTrue(Double.isNaN(ThermalModel.local(-1, 1, 0)));
        assertEquals(250, ThermalModel.local(250, Double.NaN, 0), 1e-9);
        assertEquals(375, ThermalModel.local(250, 7, Double.NaN), 1e-9);
    }
}
