package fr.eriniumgroup.space.api.ownership;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import java.util.Collection;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;

/** Interroge les fournisseurs de propriété. */
public interface OwnershipService {

    /**
     * {@return au nom de qui une nouvelle chose de ce joueur doit être créée, selon la configuration}
     *
     * @param player le joueur
     */
    Owner of(Player player);

    /**
     * {@return {@code true} si ce joueur a ce droit ; {@code false} si le fournisseur est inconnu}
     *
     * @param owner  le propriétaire
     * @param player le joueur
     * @param action le droit
     */
    boolean may(Owner owner, UUID player, Id action);

    /**
     * {@return tous les propriétaires dont le joueur est membre, lui-même compris}
     *
     * @param player le joueur
     */
    Collection<Owner> ownersOf(UUID player);

    /**
     * {@return le nom à montrer ; la clé brute si le fournisseur est inconnu}
     *
     * @param owner le propriétaire
     */
    Label name(Owner owner);
}
