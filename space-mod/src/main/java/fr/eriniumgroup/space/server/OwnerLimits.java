package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.bridge.rank.RankBridge;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;

/**
 * Le plafond d'un propriétaire : la règle d'un mod d'abord, puis, pour un joueur, son grade et la permission de Forge,
 * enfin le réglage du serveur.
 */
public final class OwnerLimits {
    private OwnerLimits() {
    }

    /**
     * {@return le plafond, négatif pour aucune limite, zéro pour rien}
     *
     * @param server  le serveur
     * @param kind    la sorte, une constante d'{@link OwnerLimit}
     * @param owner   le propriétaire, {@code null} quand la chose n'en a pas : aucun plafond par propriétaire
     * @param setting le réglage du serveur, où zéro veut dire sans limite
     */
    public static int of(MinecraftServer server, Id kind, @Nullable Owner owner, int setting) {
        if (owner == null) {
            return -1;
        }
        for (OwnerLimit rule : EriniumSpace.registrations().ownerLimits.sorted()) {
            OptionalInt answer = ModCalls.ask("owner limit of " + kind, OptionalInt.empty(),
                    () -> rule.limit(server, kind, owner));
            if (answer.isPresent()) {
                return Math.max(answer.getAsInt(), -1);
            }
        }
        Optional<UUID> player = Permissions.playerOf(owner);
        if (player.isPresent()) {
            OptionalInt ranked = kind.equals(OwnerLimit.VESSELS) ? RankBridge.vesselLimit(player.get())
                    : kind.equals(OwnerLimit.REGIONS) ? RankBridge.regionLimit(player.get()) : OptionalInt.empty();
            if (ranked.isPresent()) {
                return ranked.getAsInt();
            }
            OptionalInt granted = ForgePermissions.limit(server, player.get(), kind);
            if (granted.isPresent()) {
                return granted.getAsInt();
            }
        }
        return setting == 0 ? -1 : setting;
    }
}
