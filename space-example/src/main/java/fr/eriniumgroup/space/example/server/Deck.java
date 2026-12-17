package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Le pont d'observation : de là, un opérateur regarde l'astre de son choix. */
public final class Deck {
    /** Qui regarde depuis le pont, au choix de la commande. */
    private static final Set<UUID> WATCHING = new HashSet<>();

    private Deck() {
    }

    /** Emmène ce joueur sur le pont, en orbite autour de {@code body}. Faux sans dimension spatiale. */
    public static boolean observe(ServerPlayer player, Body body) {
        MinecraftServer server = player.server;
        if (Game.spaceLevel(server) == null) {
            return false;
        }
        SpaceService space = Game.space(server);
        Region deck = Game.regions(server, Ids.DECK).stream().findFirst().orElseGet(() -> space.regions()
                .request(Ids.DECK).inSpace(Ids.SPACE, 1, 1).name(Label.literal("Observation deck"))
                .data(new CompoundTag()).create());
        Stations.buildDock(Game.spaceLevel(server), Game.dock(deck));
        Shuttles.leave(player);
        Stations.arrive(player, deck);
        // À cette phase on arrive plutôt du côté éclairé de l'astre.
        space.viewpoints().follow(player, Stations.lowOrbit(body, 2.5, 2.6));
        WATCHING.add(player.getUUID());
        return true;
    }

    /** Qui a quitté le pont retrouve sa propre vue. */
    static void tick(MinecraftServer server) {
        WATCHING.removeIf(id -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) {
                return true;
            }
            if (Game.inSpace(player) && Game.here(player, Ids.DECK).isPresent()) {
                return false;
            }
            Game.space(server).viewpoints().clear(player);
            return true;
        });
    }

    /** Parti du jeu ou mort : la vue du pont ne le suit pas. Le moteur la garderait jusqu'à ce qu'on la retire. */
    static void forget(ServerPlayer player) {
        if (WATCHING.remove(player.getUUID())) {
            Game.space(player.server).viewpoints().clear(player);
        }
    }
}
