package fr.eriniumgroup.space.core.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * The atmosphere of a body: an exponential pressure profile, its gases and the temperature at the surface. Immutable.
 *
 * @param surfacePressureKpa  the pressure at the surface in kilopascals, zero for no air
 * @param scaleHeight         the altitude in metres over which the pressure is divided by {@code e}; positive when there
 *                            is pressure
 * @param ceiling             the altitude in metres above which there is no air at all; infinite for none
 * @param composition         the share of each gas, from 0 to 1, their sum at most 1; empty shares are dropped
 * @param surfaceTemperatureK the temperature at the surface in kelvins; {@code NaN} when not declared, it is then
 *                            derived from the light the body receives
 */
public record AtmosphereProfile(double surfacePressureKpa, double scaleHeight, double ceiling,
        Map<Id, Double> composition, double surfaceTemperatureK) {
    /** No air and no declared temperature. */
    public static final AtmosphereProfile NONE =
            new AtmosphereProfile(0, 0, Double.POSITIVE_INFINITY, Map.of(), Double.NaN);

    /** Tolerance on the sum of the shares: {@code 0.78 + 0.21 + 0.01} is not exactly one in floating point. */
    private static final double SUM_SLACK = 1e-6;

    /**
     * Checks the values and copies the composition.
     *
     * @param surfacePressureKpa  the pressure at the surface in kilopascals, zero for no air
     * @param scaleHeight         the scale height in metres
     * @param ceiling             the altitude above which there is no air; infinite for none
     * @param composition         the share of each gas
     * @param surfaceTemperatureK the temperature at the surface in kelvins, or {@code NaN}
     * @throws IllegalArgumentException if a value is impossible
     */
    public AtmosphereProfile {
        require(surfacePressureKpa >= 0 && Double.isFinite(surfacePressureKpa), "the pressure must not be negative",
                surfacePressureKpa);
        require(scaleHeight >= 0 && Double.isFinite(scaleHeight) && (surfacePressureKpa == 0 || scaleHeight > 0),
                "the scale height must be positive", scaleHeight);
        require(ceiling >= 0, "the ceiling must not be negative", ceiling);
        require(Double.isNaN(surfaceTemperatureK)
                        || surfaceTemperatureK > 0 && Double.isFinite(surfaceTemperatureK),
                "the temperature must be positive", surfaceTemperatureK);
        Map<Id, Double> shares = new TreeMap<>();
        double sum = 0;
        for (Map.Entry<Id, Double> gas : composition.entrySet()) {
            double share = gas.getValue();
            require(share >= 0 && share <= 1, "the share of " + gas.getKey() + " must be between 0 and 1", share);
            sum += share;
            if (share > 0) {
                shares.put(Objects.requireNonNull(gas.getKey(), "gas"), share);
            }
        }
        require(sum <= 1 + SUM_SLACK, "the shares add up to more than 1", sum);
        composition = Collections.unmodifiableMap(shares);
    }

    private static void require(boolean condition, String message, double value) {
        if (!condition) {
            throw new IllegalArgumentException("atmosphere: " + message + ": " + value);
        }
    }

    /**
     * {@return the pressure in kilopascals at this altitude} Below the surface, or at an unknown altitude, the surface
     * pressure.
     *
     * @param altitude the altitude above the surface, in metres
     */
    public double pressureAt(double altitude) {
        if (surfacePressureKpa == 0) {
            return 0;
        }
        double above = altitude > 0 ? altitude : 0;
        if (above > ceiling) {
            return 0;
        }
        return surfacePressureKpa * Math.exp(-above / scaleHeight);
    }

    /**
     * {@return the partial pressure of a gas in kilopascals at this altitude, zero if the gas is not there}
     *
     * @param gas      the gas
     * @param altitude the altitude above the surface, in metres
     */
    public double partialKpa(Id gas, double altitude) {
        return composition.getOrDefault(gas, 0.0) * pressureAt(altitude);
    }

    /**
     * {@return whether there is enough of this gas to breathe it: it is there, and its partial pressure is at least the
     * threshold}
     *
     * @param oxygen   the gas that is breathed
     * @param minKpa   the lowest partial pressure that will do, in kilopascals
     * @param altitude the altitude above the surface, in metres
     */
    public boolean breathable(Id oxygen, double minKpa, double altitude) {
        double partial = partialKpa(oxygen, altitude);
        return partial > 0 && partial >= minKpa;
    }
}
