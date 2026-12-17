package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;

/** La forme d'une zone, autour de sa place. */
public interface ZoneShape {

    /** {@return l'identifiant de la sorte de forme} */
    Id type();

    /** {@return ses paramètres en JSON, tels que la fabrique les relit} */
    String params();

    /**
     * {@return {@code true} si ce point est dedans}
     *
     * @param offset le point, en mètres depuis la place de la zone, dans son repère
     */
    boolean contains(Vec3d offset);

    /** {@return le rayon d'une sphère qui la contient entière, pour les recherches} */
    double boundingRadius();

    /** Relit une sorte de forme. */
    interface Factory {

        /** {@return la sorte} */
        Id type();

        /**
         * {@return la forme décrite}
         *
         * @param params les paramètres en JSON
         * @throws IllegalArgumentException s'ils sont invalides
         */
        ZoneShape read(String params);
    }
}
