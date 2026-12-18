package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.world.entity.Entity;

/**
 * Le corps d'un véhicule dans un monde : entités, blocs en mouvement, moteur physique. Appelé depuis le fil du serveur.
 * Tant qu'il existe, il fait foi : le moteur lit sa place et la garde dans l'état du véhicule.
 */
public interface VesselBody {

    /** {@return la place du corps dans son monde} */
    WorldPos location();

    /**
     * {@return la pose actuelle du corps, traduite dans le repère de l'espace} Elle n'est pas lue pour un véhicule en
     * vol : le moteur tient alors sa place d'après le chemin que le corps fait dans la zone.
     */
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

    /**
     * {@return {@code true} quand le corps répond à tout : sièges et réserves connus} {@code true} par défaut. Le moteur
     * attend ce moment pour publier {@code VesselBodyAttachedEvent}.
     */
    default boolean ready() {
        return true;
    }

    /**
     * {@return {@code true} si cette entité est le corps lui-même ou une de ses pièces} Le moteur ne la traite alors pas
     * comme une entité isolée (sortie d'atmosphère). Par défaut : celle dont l'UUID est {@link #key}.
     *
     * @param entity une entité du monde du corps
     */
    default boolean holds(Entity entity) {
        return key().filter(entity.getUUID()::equals).isPresent();
    }
}
