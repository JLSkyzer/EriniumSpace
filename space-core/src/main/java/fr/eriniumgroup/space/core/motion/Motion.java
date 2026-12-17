package fr.eriniumgroup.space.core.motion;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.Objects;

/**
 * Une loi de mouvement et ses paramètres, telle qu'elle s'écrit dans les données et les sauvegardes. Le
 * {@link MotionType} du même identifiant la lit.
 *
 * <p>Un type inconnu (mod retiré) est conservé tel quel : ce qui le suit n'a simplement pas de position.
 *
 * <p><strong>Conventions.</strong> Longueurs en mètres, durées en secondes d'univers, angles en radians (comme
 * {@link OrbitElements} et {@link fr.eriniumgroup.space.core.coordinates.Quat}).
 *
 * <ul>
 * <li>{@link #FIXED} : les coordonnées sont dans le repère de ce autour de quoi l'on est, et <strong>tournent avec
 * lui</strong> (un débris accroché à un véhicule le suit quand il pivote) ; la chose en prend aussi l'orientation. La
 * pose d'un astre ou de l'origine d'un système n'est pas tournée : sa rotation sur lui-même n'en fait pas partie.</li>
 * <li>{@link #KEPLER} et {@link #HYPERBOLIC} : les éléments sont dans les axes du système et ne tournent avec
 * rien ; la chose n'est pas tournée.</li>
 * </ul>
 *
 * @param type    le type de mouvement
 * @param params  les paramètres, un objet JSON dont le type décide les champs
 * @param version la version de la forme des paramètres, ou {@link #CURRENT} pour des paramètres écrits par le code qui
 *                tourne ; le moteur écrit alors sur disque la version du type. Dans un data pack, une version absente
 *                vaut zéro.
 */
public record Motion(Id type, String params, int version) {
    /** Version des paramètres construits par le code en cours : celle du type chargé. */
    public static final int CURRENT = -1;
    /** Fixe par rapport à ce autour de quoi l'on est ; champs {@code x}, {@code y}, {@code z} en mètres, ou aucun. */
    public static final Id FIXED = new Id("eriniumspace", "fixed");
    /**
     * Orbite fermée ; champs {@code semi_major_axis}, {@code eccentricity} (moins de 1), {@code inclination},
     * {@code ascending_node}, {@code argument_of_periapsis}, {@code mean_anomaly_at_epoch} et {@code period}, ceux de
     * {@link OrbitElements}.
     */
    public static final Id KEPLER = new Id("eriniumspace", "kepler");
    /**
     * Trajectoire ouverte : survol, objet interstellaire. Champs {@code semi_major_axis} (sa valeur absolue, positive),
     * {@code eccentricity} (plus de 1), {@code inclination}, {@code ascending_node}, {@code argument_of_periapsis},
     * {@code mean_anomaly_at_epoch} (anomalie moyenne hyperbolique à l'heure zéro, sans borne) et {@code mean_motion}
     * (radians par seconde d'univers, positif).
     */
    public static final Id HYPERBOLIC = new Id("eriniumspace", "hyperbolic");

    /**
     * Refuse les valeurs nulles.
     *
     * @param type    le type de mouvement
     * @param params  les paramètres, un objet JSON dont le type décide les champs
     * @param version la version de leur forme, ou {@link #CURRENT}
     * @throws IllegalArgumentException si la version est négative et n'est pas {@link #CURRENT}
     */
    public Motion {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(params, "params");
        if (version < CURRENT) {
            throw new IllegalArgumentException("invalid motion version " + version);
        }
    }

    /**
     * Des paramètres écrits par le code en cours.
     *
     * @param type   le type de mouvement
     * @param params les paramètres
     */
    public Motion(Id type, String params) {
        this(type, params, CURRENT);
    }

    /** {@return l'immobilité, au centre de ce autour de quoi l'on est} */
    public static Motion still() {
        return new Motion(FIXED, "{}");
    }

    /**
     * {@return une place fixe dans le repère de ce autour de quoi l'on est}
     *
     * @param x mètres sur son axe x
     * @param y mètres sur son axe y
     * @param z mètres sur son axe z
     * @throws IllegalArgumentException si une coordonnée n'est pas finie
     */
    public static Motion fixed(double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("a fixed place must be finite");
        }
        return new Motion(FIXED, "{\"x\":" + x + ",\"y\":" + y + ",\"z\":" + z + "}");
    }

    /**
     * {@return une orbite fermée}
     *
     * @param orbit ses éléments
     */
    public static Motion kepler(OrbitElements orbit) {
        return new Motion(KEPLER, "{\"semi_major_axis\":" + orbit.semiMajorAxis()
                + ",\"eccentricity\":" + orbit.eccentricity()
                + ",\"inclination\":" + orbit.inclination()
                + ",\"ascending_node\":" + orbit.ascendingNode()
                + ",\"argument_of_periapsis\":" + orbit.argumentOfPeriapsis()
                + ",\"mean_anomaly_at_epoch\":" + orbit.meanAnomalyAtEpoch()
                + ",\"period\":" + orbit.period() + "}");
    }
}
