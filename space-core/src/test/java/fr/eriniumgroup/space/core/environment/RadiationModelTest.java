package fr.eriniumgroup.space.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RadiationModelTest {
    private static final double S = 4000;

    @Test
    void fluxFallsWithTheSquareOfTheDistance() {
        assertEquals(40, RadiationModel.flux(S, 10, 0, 0), 1e-12);
        assertEquals(10, RadiationModel.flux(S, 20, 0, 0), 1e-12);
    }

    @Test
    void shieldingOfOneBlocksEverything() {
        assertEquals(20, RadiationModel.flux(S, 10, 0, 0.5), 1e-12);
        assertEquals(0, RadiationModel.flux(S, 10, 1, 1), 0);
        assertEquals(0, RadiationModel.flux(S, 10, 1, 2), 0);
        assertEquals(40, RadiationModel.flux(S, 10, 0, -1), 1e-12);
        assertEquals(40, RadiationModel.flux(S, 10, 0, Double.NaN), 1e-12);
    }

    @Test
    void solarActivityRaisesTheFlux() {
        double quiet = RadiationModel.flux(S, 10, 0, 0);
        double half = RadiationModel.flux(S, 10, 0.5, 0);
        double storm = RadiationModel.flux(S, 10, 1, 0);
        assertTrue(quiet < half && half < storm, quiet + " " + half + " " + storm);
        assertEquals(2 * quiet, storm, 1e-12);
        // Au-delà du plus fort orage du moteur, ce qu'un mod demande.
        assertEquals(6 * quiet, RadiationModel.flux(S, 10, 5, 0), 1e-12);
        assertEquals(quiet, RadiationModel.flux(S, 10, Double.NaN, 0), 1e-12);
    }

    @Test
    void theFluxIsNeverInfinite() {
        assertEquals(0, RadiationModel.flux(0, 10, 1, 0), 0);
        for (double distance : new double[] {0, -1, Double.NaN, 1e-200}) {
            assertTrue(Double.isNaN(RadiationModel.flux(S, distance, 0, 0)), "distance " + distance);
        }
        for (double strength : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertTrue(Double.isNaN(RadiationModel.flux(strength, 10, 0, 0)), "strength " + strength);
        }
    }
}
