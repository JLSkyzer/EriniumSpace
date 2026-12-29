package fr.eriniumgroup.space.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GravityLawTest {
    private static final double G = 9.81;
    private static final double R = 10_000;

    @Test
    void gravityFallsWithTheSquareOfTheDistance() {
        assertEquals(G, GravityLaw.at(G, R, 0, true), 1e-12);
        assertEquals(G / 4, GravityLaw.at(G, R, R, true), 1e-12);
        assertEquals(G / 16, GravityLaw.at(G, R, 3 * R, true), 1e-12);
    }

    @Test
    void gravityIsConstantWithoutFalloff() {
        assertEquals(G, GravityLaw.at(G, R, R, false), 0);
        assertEquals(G, GravityLaw.at(G, R, 1e12, false), 0);
    }

    @Test
    void gravityNeverNaNWhateverTheInput() {
        for (double radius : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertEquals(G, GravityLaw.at(G, radius, 500, true), 0, "radius " + radius);
        }
        assertEquals(G, GravityLaw.at(G, R, -50, true), 0, "below the surface");
        assertEquals(G, GravityLaw.at(G, R, Double.NaN, true), 0, "unknown altitude");
        assertEquals(0, GravityLaw.at(G, R, Double.POSITIVE_INFINITY, true), 0, "infinitely far");
        for (double gravity : new double[] {Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
            assertEquals(0, GravityLaw.at(gravity, R, 0, true), 0, "surface gravity " + gravity);
        }
        // Une pesanteur négative repousse, et faiblit de la même façon avec l'altitude.
        assertEquals(-G, GravityLaw.at(-G, R, 0, true), 0);
        assertEquals(-G / 4, GravityLaw.at(-G, R, R, true), 1e-9);
        assertEquals(-G, GravityLaw.at(-G, R, R, false), 0);
        double[] odd = {Double.NaN, Double.NEGATIVE_INFINITY, -1, 0, 1, 1e308, Double.MAX_VALUE, Double.POSITIVE_INFINITY};
        for (double gravity : odd) {
            for (double radius : odd) {
                for (double altitude : odd) {
                    double result = GravityLaw.at(gravity, radius, altitude, true);
                    assertTrue(Double.isFinite(result), gravity + " " + radius + " " + altitude + " gives " + result);
                }
            }
        }
    }
}
