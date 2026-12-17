package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Optional;
import java.util.UUID;

/**
 * Le corps d'un véhicule dans un monde : entités, blocs en mouvement, moteur physique. Appelé depuis le fil du serveur.
 * Tant qu'il existe, il fait foi : le moteur lit sa place et la garde dans l'état du véhicule.
 */
public interface VesselBody {

    /** {@return la place du corps dans son monde} */
    WorldPos location();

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

    /**
     * {@return ce par quoi son fournisseur le retrouve ; vide par défaut} Demandé à un corps d'un fournisseur
     * {@link VesselBodyProvider#persistent() persistant} : le moteur le garde et le rend par {@link Vessel#bodyKey}.
     */
    default Optional<UUID> key() {
        return Optional.empty();
    }

    /** {@return {@code false} quand le corps n'existe plus (chunk déchargé, détruit) : le moteur le lâche} */
    default boolean valid() {
        return true;
    }
}
