package fr.eriniumgroup.space.bridge.rank;

import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;

/**
 * Erinium Rank Renewed est facultatif : rien d'autre que ce paquet ne le touche, et rien de lui n'est chargé quand il
 * est absent. Absent, chaque question reçoit « rien à dire » : les réglages du serveur et le niveau d'opérateur
 * décident.
 */
public final class RankBridge {
    private RankBridge() {
    }

    public static boolean present() {
        return ModList.get().isLoaded("erinium_rank_renewed");
    }

    /** Déclare les permissions, au chargement. */
    public static void register() {
        if (present()) {
            RankPermissions.register();
        }
    }

    /** La permission {@code eriniumspace.admin}. */
    public static boolean isAdmin(ServerPlayer player) {
        return present() && RankPermissions.admin(player);
    }

    /** La permission {@code eriniumspace.command.<command>}. */
    public static boolean command(ServerPlayer player, String command) {
        return present() && RankPermissions.command(player, command);
    }

    /** La limite de véhicules donnée par le rang de ce joueur ; vide s'il n'en donne pas. */
    public static OptionalInt vesselLimit(UUID player) {
        return present() ? RankPermissions.vessels(player) : OptionalInt.empty();
    }

    /** La limite de régions donnée par le rang de ce joueur ; vide s'il n'en donne pas. */
    public static OptionalInt regionLimit(UUID player) {
        return present() ? RankPermissions.regions(player) : OptionalInt.empty();
    }
}
