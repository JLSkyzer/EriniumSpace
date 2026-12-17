package fr.eriniumgroup.space.core.orbits;

/**
 * Orbite elliptique autour d'un parent. Angles en radians, période en secondes de jeu, donnée explicitement : à
 * l'échelle compressée du jeu elle ne se déduit pas des masses.
 */
public record OrbitElements(double semiMajorAxis, double eccentricity, double inclination, double ascendingNode,
        double argumentOfPeriapsis, double meanAnomalyAtEpoch, double period) {

    public OrbitElements {
        require(semiMajorAxis > 0 && Double.isFinite(semiMajorAxis), "semi_major_axis must be positive");
        require(eccentricity >= 0 && eccentricity < 1, "eccentricity must be in [0, 1)");
        require(Double.isFinite(inclination), "inclination must be finite");
        require(Double.isFinite(ascendingNode), "ascending_node must be finite");
        require(Double.isFinite(argumentOfPeriapsis), "argument_of_periapsis must be finite");
        require(Double.isFinite(meanAnomalyAtEpoch), "mean_anomaly_at_epoch must be finite");
        require(period > 0 && Double.isFinite(period), "period must be positive");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
