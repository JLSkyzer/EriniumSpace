package fr.eriniumgroup.space.core.orbits;

import fr.eriniumgroup.space.core.coordinates.Vec3d;

/**
 * Position et vitesse sur une orbite à toute date, relatives au parent. Le plan de référence est XZ et Y monte,
 * comme dans Minecraft.
 */
public final class Orbits {
    private static final double TWO_PI = 2 * Math.PI;

    private Orbits() {
    }

    /**
     * {@return la position relative au parent, en mètres}
     *
     * @param orbit l'orbite
     * @param time  l'heure d'univers en secondes
     */
    public static Vec3d positionAt(OrbitElements orbit, double time) {
        double e = orbit.eccentricity();
        double anomaly = eccentricAnomaly(orbit, time);
        return toReference(orbit, orbit.semiMajorAxis() * (Math.cos(anomaly) - e),
                orbit.semiMajorAxis() * Math.sqrt(1 - e * e) * Math.sin(anomaly));
    }

    /**
     * {@return la vitesse relative au parent, en mètres par seconde d'univers}
     *
     * @param orbit l'orbite
     * @param time  l'heure d'univers en secondes
     */
    public static Vec3d velocityAt(OrbitElements orbit, double time) {
        double e = orbit.eccentricity();
        double anomaly = eccentricAnomaly(orbit, time);
        double rate = TWO_PI / orbit.period() / (1 - e * Math.cos(anomaly));
        return toReference(orbit, -orbit.semiMajorAxis() * Math.sin(anomaly) * rate,
                orbit.semiMajorAxis() * Math.sqrt(1 - e * e) * Math.cos(anomaly) * rate);
    }

    /**
     * {@return un point du plan d'une trajectoire, dans le repère de référence} Le plan a son axe {@code x} vers le
     * périastre.
     *
     * @param x                   vers le périastre
     * @param y                   un quart de tour plus loin, dans le sens du mouvement
     * @param inclination         inclinaison sur le plan de référence, en radians
     * @param ascendingNode       longitude du nœud ascendant, en radians
     * @param argumentOfPeriapsis argument du périastre, en radians
     */
    public static Vec3d fromPlane(double x, double y, double inclination, double ascendingNode,
            double argumentOfPeriapsis) {
        double cosW = Math.cos(argumentOfPeriapsis);
        double sinW = Math.sin(argumentOfPeriapsis);
        double cosI = Math.cos(inclination);
        double sinI = Math.sin(inclination);
        double cosO = Math.cos(ascendingNode);
        double sinO = Math.sin(ascendingNode);
        double px = x * cosW - y * sinW;
        double py = x * sinW + y * cosW;
        return new Vec3d(px * cosO - py * cosI * sinO, py * sinI, px * sinO + py * cosI * cosO);
    }

    /** Résout l'équation de Kepler M = E - e sin E : Newton, avec repli sur la bissection. */
    private static double eccentricAnomaly(OrbitElements orbit, double time) {
        // Le reste par la période d'abord : multiplier une grande date par n perdrait la précision.
        double mean = orbit.meanAnomalyAtEpoch() + TWO_PI * ((time % orbit.period()) / orbit.period());
        mean %= TWO_PI;
        if (mean < 0) {
            mean += TWO_PI;
        }
        double e = orbit.eccentricity();
        double anomaly = e < 0.8 ? mean : Math.PI;
        double low = 0;
        double high = TWO_PI;
        for (int i = 0; i < 100; i++) {
            double error = anomaly - e * Math.sin(anomaly) - mean;
            if (Math.abs(error) < 1e-12) {
                break;
            }
            if (error > 0) {
                high = anomaly;
            } else {
                low = anomaly;
            }
            double next = anomaly - error / (1 - e * Math.cos(anomaly));
            anomaly = next > low && next < high ? next : (low + high) / 2;
        }
        return anomaly;
    }

    /** Du plan de l'orbite vers le repère de référence (périastre, inclinaison, nœud). */
    private static Vec3d toReference(OrbitElements orbit, double x, double y) {
        return fromPlane(x, y, orbit.inclination(), orbit.ascendingNode(), orbit.argumentOfPeriapsis());
    }
}
