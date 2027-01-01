package fr.eriniumgroup.space.bridge.rank;

import fr.eriniumgroup.api.PermissionKey;
import fr.eriniumgroup.api.PermissionKeys;
import fr.eriniumgroup.api.RankAPI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/** Les clés de permission. Chargée seulement quand Erinium Rank Renewed est là. */
final class RankPermissions {
    /** Valeur d'une limite qu'aucun rang ne fixe : le réglage du serveur décide. */
    private static final int UNSET = -1;

    private static final PermissionKey<Boolean> ADMIN = PermissionKey.bool("eriniumspace.admin", false,
            "Act on any space vessel, object or region");
    private static final PermissionKey<Integer> VESSELS = PermissionKey.integer("eriniumspace.vessel.max", UNSET,
            "Space vehicles one may own; -1 for the server setting");
    private static final PermissionKey<Integer> REGIONS = PermissionKey.integer("eriniumspace.region.max", UNSET,
            "Space regions one may own; -1 for the server setting");
    private static final Map<String, PermissionKey<Boolean>> COMMANDS = new LinkedHashMap<>();

    static {
        for (String command : List.of("event", "time", "stats", "check", "backup", "dock", "undock", "links", "energy", "environment",
                "zone", "sector", "meteor", "dimension", "surface", "holds", "craft", "procedural", "structure")) {
            COMMANDS.put(command, PermissionKey.bool("eriniumspace.command." + command, false,
                    "Use /space " + command.replace('.', ' ')));
        }
    }

    private RankPermissions() {
    }

    static void register() {
        PermissionKeys.register(ADMIN);
        PermissionKeys.register(VESSELS);
        PermissionKeys.register(REGIONS);
        COMMANDS.values().forEach(PermissionKeys::register);
    }

    static boolean admin(ServerPlayer player) {
        return RankAPI.get(player, ADMIN);
    }

    static boolean command(ServerPlayer player, String command) {
        PermissionKey<Boolean> key = COMMANDS.get(command);
        return key != null && RankAPI.get(player, key);
    }

    private static OptionalInt limit(UUID player, PermissionKey<Integer> key) {
        int value = RankAPI.get(player, key);
        return value < 0 ? OptionalInt.empty() : OptionalInt.of(value);
    }

    static OptionalInt vessels(UUID player) {
        return limit(player, VESSELS);
    }

    static OptionalInt regions(UUID player) {
        return limit(player, REGIONS);
    }
}
