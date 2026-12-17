package fr.eriniumgroup.space.core.orbits;

/**
 * Orbite elliptique autour d'un parent. Angles en radians, période en secondes de jeu, donnée explicitement : à
 * l'échelle compressée du jeu elle ne se déduit pas des masses.
 *
 * @param semiMajorAxis       demi-grand axe en mètres
 * @param eccentricity        excentricité, de 0 (cercle) à moins de 1
 * @param inclination         inclinaison sur le plan de référence
 * @param ascendingNode       longitude du nœud ascendant
 * @param argumentOfPeriapsis argument du périastre
 * @param meanAnomalyAtEpoch  anomalie moyenne à l'heure zéro de l'univers
 * @param period              durée d'une révolution en secondes d'univers
 */
public record OrbitElements(double semiMajorAxis, double eccentricity, double inclination, double ascendingNode,
        double argumentOfPeriapsis, double meanAnomalyAtEpoch, double period) {

    /** Borne qui garde la somme d'une chaîne de parents loin du débordement d'un {@code long}. */
    public static final double MAX = 1e15;

    /**
     * Vérifie les bornes.
     *
     * @param semiMajorAxis       demi-grand axe en mètres
     * @param eccentricity        excentricité, de 0 (cercle) à moins de 1
     * @param inclination         inclinaison sur le plan de référence
     * @param ascendingNode       longitude du nœud ascendant
     * @param argumentOfPeriapsis argument du périastre
     * @param meanAnomalyAtEpoch  anomalie moyenne à l'heure zéro de l'univers
     * @param period              durée d'une révolution en secondes d'univers
     * @throws IllegalArgumentException si une valeur en sort
     */
    public OrbitElements {
        require(semiMajorAxis > 0 && semiMajorAxis <= MAX, "semi_major_axis must be between 0 and 1e15");
        require(eccentricity >= 0 && eccentricity < 1, "eccentricity must be in [0, 1)");
        require(Double.isFinite(inclination), "inclination must be finite");
        require(Double.isFinite(ascendingNode), "ascending_node must be finite");
        require(Double.isFinite(argumentOfPeriapsis), "argument_of_periapsis must be finite");
        require(Double.isFinite(meanAnomalyAtEpoch), "mean_anomaly_at_epoch must be finite");
        require(period >= 1 && period <= MAX, "period must be between 1 and 1e15 seconds");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
