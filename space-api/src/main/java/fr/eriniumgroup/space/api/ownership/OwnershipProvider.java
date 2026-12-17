package fr.eriniumgroup.space.api.ownership;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/**
 * Une sorte de propriétaire : faction, ville, île, entreprise. Le moteur fournit le joueur et l'équipe de Minecraft.
 * Appelé depuis le fil du serveur ; une réponse de droit qui lève vaut un refus.
 */
public interface OwnershipProvider {

    /** {@return son identifiant, celui de {@link Owner#provider()}} */
    Id id();

    /**
     * {@return {@code true} si ce joueur en est membre}
     *
     * @param owner  le propriétaire
     * @param player le joueur, présent ou non
     */
    boolean isMember(Owner owner, UUID player);

    /**
     * {@return {@code true} si ce joueur a ce droit} Par défaut, tout membre a tous les droits.
     *
     * @param owner  le propriétaire
     * @param player le joueur
     * @param action le droit demandé, voir {@link Actions}
     */
    default boolean may(Owner owner, UUID player, Id action) {
        return isMember(owner, player);
    }

    /**
     * {@return le nom à montrer pour ce propriétaire}
     *
     * @param owner le propriétaire
     */
    Label name(Owner owner);

    /**
     * {@return les propriétaires de cette sorte dont le joueur est membre}
     *
     * @param player le joueur
     */
    default Collection<Owner> ownersOf(UUID player) {
        return List.of();
    }

    /**
     * {@return au nom de qui ce joueur agit, quand la configuration désigne ce fournisseur pour les nouvelles
     * propriétés ; vide pour laisser le joueur}
     *
     * @param player le joueur
     */
    default Optional<Owner> defaultOwner(ServerPlayer player) {
        return Optional.empty();
    }
}
