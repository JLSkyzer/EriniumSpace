package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.coordinates.Pose;

/**
 * Le corps d'un véhicule dans un monde : entités, blocs en mouvement, moteur physique. Appelé depuis le fil du serveur.
 */
public interface VesselBody {

    /** {@return la pose actuelle du corps, traduite dans le repère de l'espace} */
    Pose pose();

    /**
     * Déplace le corps d'un coup.
     *
     * @param pose la pose voulue
     */
    void teleport(Pose pose);

    /** Retire le corps du monde. Le véhicule, lui, reste. */
    void release();

    /** {@return {@code false} quand le corps n'existe plus (chunk déchargé, détruit) : le moteur le lâche} */
    default boolean valid() {
        return true;
    }
}
