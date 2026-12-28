package fr.eriniumgroup.space.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class AirFitTest {
    private static double[] heights(double top, int count) {
        double[] heights = new double[count + 1];
        for (int i = 0; i <= count; i++) {
            heights[i] = top * i / count;
        }
        return heights;
    }

    @Test
    void anExponentialIsFoundAgain() {
        double[] heights = heights(400, 16);
        double[] ratios = new double[heights.length];
        for (int i = 0; i < heights.length; i++) {
            ratios[i] = Math.exp(-heights[i] / 600);
        }
        double fit = AirFit.scaleHeight(heights, ratios);
        assertEquals(600, fit, 0.01);
        assertEquals(0, AirFit.worstGap(fit, heights, ratios), 1e-6);
    }

    @Test
    void aPressureThatDoesNotChangeIsUniform() {
        double[] heights = heights(400, 16);
        double[] ratios = new double[heights.length];
        java.util.Arrays.fill(ratios, 1);
        double fit = AirFit.scaleHeight(heights, ratios);
        assertTrue(fit > 1e8, "scale height " + fit);
        assertTrue(AirFit.worstGap(fit, heights, ratios) < 1e-5);
    }

    /** L'exemple : Terra, loi 50 / 150 / 20, air de 8 500 m ; du niveau de la mer (63) à la sortie (500). */
    @Test
    void theGapWithAnAltitudeLawIsTheSmallestAnExponentialCanMake() {
        AltitudeLaw law = BuiltinAltitudeLaws.exponentialFade(50, 150, 20);
        AtmosphereProfile air = new AtmosphereProfile(101.325, 8500, 40_000, Map.of(), 288);
        double[] heights = heights(437, 437);
        double[] ratios = new double[heights.length];
        for (int i = 0; i < heights.length; i++) {
            ratios[i] = air.pressureAt(law.altitude(heights[i])) / air.surfacePressureKpa();
        }
        double fit = AirFit.scaleHeight(heights, ratios);
        double gap = AirFit.worstGap(fit, heights, ratios);
        StringBuilder table = new StringBuilder("air fit: scale height " + fit + " blocks, worst gap " + gap);
        for (int h : new int[] {0, 50, 100, 150, 200, 300, 437}) {
            table.append("\nheight ").append(h).append(": law ").append(ratios[h]).append(", pushed ")
                    .append(Math.exp(-h / fit));
        }
        System.out.println(table);
        assertTrue(gap < AirFit.worstGap(fit * 1.01, heights, ratios), "a higher scale height misses less");
        assertTrue(gap < AirFit.worstGap(fit * 0.99, heights, ratios), "a lower scale height misses less");
        assertTrue(gap < AirFit.worstGap(8500, heights, ratios), "the body's own scale height misses less");
        assertTrue(gap < 0.2, "gap " + gap);
    }
}
