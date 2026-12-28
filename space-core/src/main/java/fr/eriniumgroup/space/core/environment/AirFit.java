package fr.eriniumgroup.space.core.environment;

/**
 * The closest exponential to a pressure profile. A physics engine that describes the air of a world by one exponential
 * of the height cannot follow a body's altitude law: this picks the scale height whose largest miss is the smallest.
 */
public final class AirFit {
    /** A scale height this large says the same pressure everywhere. */
    public static final double UNIFORM = 1e9;
    private static final double LOWEST = 1e-3;
    /** Halvings of the range of scale heights, on a logarithmic scale: far below a block of precision. */
    private static final int STEPS = 80;

    private AirFit() {
    }

    /**
     * {@return the scale height, in blocks, of the exponential {@code exp(-height / h)} closest to these pressures, the
     * largest gap being the smallest possible}
     *
     * @param heights heights in blocks above the reference, none negative
     * @param ratios  the pressure at each height divided by the pressure at the reference
     * @throws IllegalArgumentException if the two do not have the same length
     */
    public static double scaleHeight(double[] heights, double[] ratios) {
        same(heights, ratios);
        double low = Math.log(LOWEST);
        double high = Math.log(UNIFORM);
        for (int step = 0; step < STEPS; step++) {
            double middle = (low + high) / 2;
            double scale = Math.exp(middle);
            double over = 0;
            double under = 0;
            for (int i = 0; i < heights.length; i++) {
                double miss = Math.exp(-heights[i] / scale) - ratios[i];
                over = Math.max(over, miss);
                under = Math.max(under, -miss);
            }
            // La courbe monte avec la hauteur d'échelle : trop haute, elle dépasse plus qu'elle ne manque.
            if (over > under) {
                high = middle;
            } else {
                low = middle;
            }
        }
        return Math.exp((low + high) / 2);
    }

    /**
     * {@return the largest gap between the exponential of this scale height and these pressures, as a share of the
     * pressure at the reference}
     *
     * @param scale   the scale height in blocks
     * @param heights heights in blocks above the reference
     * @param ratios  the pressure at each height divided by the pressure at the reference
     * @throws IllegalArgumentException if heights and ratios do not have the same length
     */
    public static double worstGap(double scale, double[] heights, double[] ratios) {
        same(heights, ratios);
        double worst = 0;
        for (int i = 0; i < heights.length; i++) {
            worst = Math.max(worst, Math.abs(Math.exp(-heights[i] / scale) - ratios[i]));
        }
        return worst;
    }

    private static void same(double[] heights, double[] ratios) {
        if (heights.length != ratios.length) {
            throw new IllegalArgumentException(heights.length + " heights for " + ratios.length + " pressures");
        }
    }
}
