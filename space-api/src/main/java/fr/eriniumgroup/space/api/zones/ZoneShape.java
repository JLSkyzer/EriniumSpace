package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;

/**
 * La forme d'une zone, autour de sa place. Elle est décrite dans le repère de la zone, qui <strong>tourne avec
 * lui</strong> : une zone fixée à un véhicule ({@code Motion.FIXED}) pivote avec le véhicule ; une zone en orbite garde
 * les axes du système.
 */
public interface ZoneShape {

    /** {@return l'identifiant de la sorte de forme} */
    Id type();

    /** {@return ses paramètres en JSON, à la version actuelle de la fabrique, qui les relit} */
    String params();

    /**
     * {@return {@code true} si ce point est dedans}
     *
     * @param offset le point, en mètres depuis la place de la zone, dans le repère de la zone (orientation déjà
     *               défaite par le moteur)
     */
    boolean contains(Vec3d offset);

    /**
     * {@return le rayon d'une sphère qui la contient entière, pour les recherches} Il range la zone par endroits et
     * n'est relu que quand une zone change : il ne dépend que des paramètres. Trop petit, la zone est manquée. Si la
     * méthode lève, le dernier rayon est gardé, et il est redemandé environ une minute plus tard.
     */
    double boundingRadius();

    /** Relit une sorte de forme. */
    interface Factory {

        /** {@return la sorte} */
        Id type();

        /** {@return la version actuelle de la forme des paramètres} */
        default int version() {
            return 0;
        }

        /**
         * {@return les paramètres convertis à la version actuelle} Appliqué à ceux que le moteur a sauvegardés sous une
         * version plus ancienne. Si la méthode lève, ou si leur version est plus récente, ils sont gardés tels quels et
         * la zone est sans effet.
         *
         * @param params      les paramètres lus
         * @param fromVersion la version sous laquelle ils ont été écrits
         */
        default String upgrade(String params, int fromVersion) {
            return params;
        }

        /**
         * {@return la forme décrite}
         *
         * @param params les paramètres en JSON
         * @throws IllegalArgumentException s'ils sont invalides
         */
        ZoneShape read(String params);
    }
}
