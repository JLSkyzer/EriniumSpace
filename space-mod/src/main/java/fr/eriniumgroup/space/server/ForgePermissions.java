package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.core.Id;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.permission.PermissionAPI;
import net.minecraftforge.server.permission.events.PermissionGatherEvent;
import net.minecraftforge.server.permission.nodes.PermissionNode;
import net.minecraftforge.server.permission.nodes.PermissionTypes;

/**
 * Les permissions de Forge du moteur, qu'un gestionnaire de permissions (LuckPerms…) peut accorder sans Erinium Rank
 * Renewed : {@code eriniumspace.admin}, {@code eriniumspace.command.<commande>} et les plafonds
 * {@code eriniumspace.limit.<sorte>}. Sans gestionnaire, aucune n'est accordée et le niveau d'opérateur et les réglages
 * décident.
 */
public final class ForgePermissions {
    /** Un plafond qu'aucun gestionnaire ne fixe. */
    private static final int UNSET = Integer.MIN_VALUE;

    private static final PermissionNode<Boolean> ADMIN = flag("admin");
    private static final Map<String, PermissionNode<Boolean>> COMMANDS = new LinkedHashMap<>();
    private static final Map<Id, PermissionNode<Integer>> LIMITS = new LinkedHashMap<>();

    static {
        for (String command : List.of("environment", "zone", "sector", "event", "time", "dimension", "surface", "holds", "craft",
                "procedural", "meteor", "structure", "stats", "check", "backup", "dock", "undock", "links", "energy")) {
            COMMANDS.put(command, flag("command." + command));
        }
        for (Id kind : List.of(OwnerLimit.VESSELS, OwnerLimit.REGIONS, OwnerLimit.ZONES, OwnerLimit.CHUNKS,
                OwnerLimit.STRUCTURE_JOBS)) {
            LIMITS.put(kind, new PermissionNode<>(EriniumSpace.ID, "limit." + kind.path(), PermissionTypes.INTEGER,
                    (player, uuid, context) -> UNSET));
        }
    }

    private ForgePermissions() {
    }

    private static PermissionNode<Boolean> flag(String name) {
        return new PermissionNode<>(EriniumSpace.ID, name, PermissionTypes.BOOLEAN, (player, uuid, context) -> false);
    }

    /** Déclare les nœuds, quand Forge les rassemble. */
    public static void gather(PermissionGatherEvent.Nodes event) {
        event.addNodes(ADMIN);
        COMMANDS.values().forEach(event::addNodes);
        LIMITS.values().forEach(event::addNodes);
    }

    static boolean admin(ServerPlayer player) {
        return ModCalls.ask("permission eriniumspace.admin", false, () -> PermissionAPI.getPermission(player, ADMIN));
    }

    static boolean command(ServerPlayer player, String command) {
        PermissionNode<Boolean> node = COMMANDS.get(command);
        return node != null && ModCalls.ask("permission of /space " + command, false,
                () -> PermissionAPI.getPermission(player, node));
    }

    static OptionalInt limit(MinecraftServer server, UUID player, Id kind) {
        PermissionNode<Integer> node = LIMITS.get(kind);
        if (node == null) {
            return OptionalInt.empty();
        }
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        int value = ModCalls.ask("permission of a limit of " + kind, UNSET, () -> online != null
                ? PermissionAPI.getPermission(online, node) : PermissionAPI.getOfflinePermission(player, node));
        return value == UNSET ? OptionalInt.empty() : OptionalInt.of(Math.max(value, -1));
    }
}
