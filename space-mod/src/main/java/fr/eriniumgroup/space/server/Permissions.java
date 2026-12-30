package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.bridge.rank.RankBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Owner;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

/** Qui peut se servir des commandes d'administration, et à qui s'appliquent les limites de rang. */
final class Permissions {
    private Permissions() {
    }

    /**
     * Le niveau d'opérateur réglé, ou la permission de la commande ou {@code eriniumspace.admin}, d'Erinium Rank Renewed
     * ou de Forge.
     *
     * @param level le niveau que la commande demande au moins, zéro pour le niveau d'opérateur seul
     */
    static Predicate<CommandSourceStack> command(String command, int level) {
        return source -> {
            // Les fonctions des packs de données sont lues avant que les réglages du serveur existent.
            int operator = SpaceConfig.SPEC.isLoaded() ? SpaceConfig.OPERATOR_LEVEL.get() : 2;
            return source.hasPermission(Math.max(level, operator))
                    || source.getEntity() instanceof ServerPlayer player
                            && (RankBridge.isAdmin(player) || RankBridge.command(player, command)
                                    || ForgePermissions.admin(player) || ForgePermissions.command(player, command));
        };
    }

    /** Le joueur qu'un propriétaire désigne ; vide pour un groupe. */
    static Optional<UUID> playerOf(Owner owner) {
        if (!owner.provider().equals(Owner.PLAYER)) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(owner.key()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
