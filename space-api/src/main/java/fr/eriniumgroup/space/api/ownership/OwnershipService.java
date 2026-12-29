package fr.eriniumgroup.space.api.ownership;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/**
 * Interroge les fournisseurs de propriété, et dit qui est opérateur.
 *
 * <p><strong>Les opérateurs peuvent toujours intervenir</strong>, sur ce qui a un propriétaire comme sur ce qui n'en a
 * pas, y compris quand le fournisseur d'un propriétaire a disparu. Ce qui n'a pas de propriétaire n'est qu'à eux, sauf
 * si son type en décide autrement. Qui est opérateur se règle : le niveau de permission de Minecraft
 * ({@code permissions.operator_level}, 2 par défaut) ou, avec Erinium Rank Renewed, la permission
 * {@code eriniumspace.admin}.
 */
public interface OwnershipService {

    /**
     * {@return au nom de qui une nouvelle chose de ce joueur doit être créée, selon la configuration}
     *
     * @param player le joueur
     */
    Owner of(ServerPlayer player);

    /**
     * {@return {@code true} si ce joueur a ce droit ; {@code false} si le fournisseur est inconnu} Les droits d'opérateur n'y comptent pas : voir
     * {@link #allows}.
     *
     * @param owner  le propriétaire
     * @param player le joueur
     * @param action le droit
     */
    boolean may(Owner owner, UUID player, Id action);

    /**
     * {@return {@code true} si ce joueur est opérateur au sens de la configuration}
     *
     * @param player le joueur
     */
    boolean isOperator(ServerPlayer player);

    /**
     * {@return {@code true} si ce joueur peut agir sur une chose de ce propriétaire : un opérateur quand le réglage
     * {@code permissions.operator_bypass} est vrai ; sinon celui à qui le propriétaire donne ce droit ; personne d'autre
     * pour ce qui n'a pas de propriétaire} Les règles par défaut des types n'appellent pas cette méthode mais
     * {@link #may} : le moteur laisse passer les opérateurs avant de les interroger.
     *
     * @param player le joueur
     * @param owner  le propriétaire de la chose, vide s'il n'y en a pas
     * @param action le droit
     */
    default boolean allows(ServerPlayer player, Optional<Owner> owner, Id action) {
        return isOperator(player) || owner.map(o -> may(o, player.getUUID(), action)).orElse(false);
    }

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
