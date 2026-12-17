package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Ce que tout le contenu de l'exemple demande au serveur : les services, les régions, les messages. */
final class Game {
    private Game() {
    }

    /** Les services du serveur en cours ; vide quand le moteur dort ou hors du fil du serveur. */
    static Optional<SpaceService> running() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null || !server.isSameThread() ? Optional.empty() : SpaceApi.of(server);
    }

    static SpaceService space(MinecraftServer server) {
        return SpaceApi.require(server);
    }

    @Nullable
    static ServerLevel spaceLevel(MinecraftServer server) {
        return server.getLevel(Ids.SPACE_LEVEL);
    }

    static boolean inSpace(ServerPlayer player) {
        return player.level().dimension() == Ids.SPACE_LEVEL;
    }

    /** Les régions de ce type. */
    static List<Region> regions(MinecraftServer server, Id type) {
        return space(server).regions().all().stream().filter(region -> region.type().equals(type))
                .map(Region.class::cast).toList();
    }

    /** La région de ce type à cet endroit. */
    static Optional<Region> at(ServerLevel level, BlockPos pos, Id type) {
        return space(level.getServer()).regions().allAt(level, pos).stream()
                .filter(region -> region.type().equals(type)).findFirst();
    }

    static Optional<Region> here(ServerPlayer player, Id type) {
        return at(player.serverLevel(), player.blockPosition(), type);
    }

    /** Le plancher au centre de la parcelle : là qu'on bâtit et qu'on arrive. */
    static BlockPos dock(Region region) {
        Box box = region.boxes().get(0);
        return new BlockPos(box.minX() + Ids.CELL_SIZE / 2, Ids.FLOOR_Y, box.minZ() + Ids.CELL_SIZE / 2);
    }

    static MutableComponent message(String key, Object... args) {
        return Component.translatable("message." + EriniumSpaceExample.ID + "." + key, args);
    }

    static void tell(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(message(key, args), false);
    }

    static Component text(Label label) {
        return label.key().isEmpty() ? Component.literal(label.fallback())
                : Component.translatableWithFallback(label.key(), label.fallback());
    }

    static String duration(double seconds) {
        long total = Math.max(1, Math.round(seconds));
        return total < 60 ? total + " s" : total / 60 + " min " + total % 60 + " s";
    }
}
