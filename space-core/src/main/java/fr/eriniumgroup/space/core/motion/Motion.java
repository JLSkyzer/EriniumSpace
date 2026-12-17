package fr.eriniumgroup.space.core.motion;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/**
 * Une loi de mouvement et ses paramètres, telle qu'elle s'écrit dans les données et les sauvegardes. Le
 * {@link MotionType} du même identifiant la lit.
 *
 * <p>Un type inconnu (mod retiré) est conservé tel quel : ce qui le suit n'a simplement pas de position.
 *
 * @param type   le type de mouvement
 * @param params les paramètres, un objet JSON dont le type décide les champs
 */
public record Motion(Id type, String params) {
    /** Fixe par rapport à ce autour de quoi l'on est ; champs {@code x}, {@code y}, {@code z} en mètres, ou aucun. */
    public static final Id FIXED = new Id("eriniumspace", "fixed");
    /**
     * Orbite fermée ; champs {@code semi_major_axis}, {@code eccentricity}, {@code inclination},
     * {@code ascending_node}, {@code argument_of_periapsis}, {@code mean_anomaly_at_epoch} (angles en degrés) et
     * {@code period} en secondes, comme l'orbite d'un data pack.
     */
    public static final Id KEPLER = new Id("eriniumspace", "kepler");
    /** Trajectoire ouverte, excentricité supérieure à un : survol, objet interstellaire. */
    public static final Id HYPERBOLIC = new Id("eriniumspace", "hyperbolic");

    /**
     * Refuse les valeurs nulles.
     *
     * @param type   le type de mouvement
     * @param params les paramètres, un objet JSON dont le type décide les champs
     */
    public Motion {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(params, "params");
    }

    /** {@return l'immobilité, au centre de ce autour de quoi l'on est} */
    public static Motion still() {
        return new Motion(FIXED, "{}");
    }
}
