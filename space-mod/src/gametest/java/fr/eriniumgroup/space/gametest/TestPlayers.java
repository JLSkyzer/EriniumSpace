package fr.eriniumgroup.space.gametest;

import com.mojang.authlib.GameProfile;
import fr.eriniumgroup.space.network.SpaceNetwork;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

public final class TestPlayers {
    private TestPlayers() {
    }

    /** Un joueur avec un vrai canal réseau, ce que le joueur simulé du jeu n'a pas. */
    public static ServerPlayer connected(GameTestHelper helper) {
        return connected(helper, UUID.randomUUID());
    }

    /** Le même avec l'identité donnée : ses données sauvegardées, s'il en a, sont lues comme à une vraie connexion. */
    public static ServerPlayer connected(GameTestHelper helper, UUID id) {
        MinecraftServer server = helper.getLevel().getServer();
        // Un nom à chacun : les équipes de Minecraft se composent par nom.
        ServerPlayer player = new ServerPlayer(server, helper.getLevel(),
                new GameProfile(id, "t" + id.toString().substring(0, 8)));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player);
        return player;
    }

    /** Les tailles des bordures envoyées à ce joueur depuis la dernière lecture. */
    static List<Double> drainBorders(ServerPlayer player) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
        channel.runPendingTasks();
        List<Double> sizes = new java.util.ArrayList<>();
        Object message;
        while ((message = channel.readOutbound()) != null) {
            if (message instanceof net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket border) {
                sizes.add(border.getNewSize());
            }
        }
        return sizes;
    }

    /** Les messages de passage envoyés à ce joueur depuis la dernière lecture, voile compris. */
    static void drainTransits(ServerPlayer player, List<SpaceNetwork.Transit> into) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
        channel.runPendingTasks();
        Object message;
        while ((message = channel.readOutbound()) != null) {
            if (message instanceof ClientboundCustomPayloadPacket payload) {
                SpaceNetwork.transitMessage(payload.getIdentifier(), payload.getData()).ifPresent(into::add);
            }
        }
    }

    /** Les étapes de passage envoyées à ce joueur depuis la dernière lecture, dans l'ordre. */
    static void drainStages(ServerPlayer player, List<Byte> into) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
        channel.runPendingTasks();
        Object message;
        while ((message = channel.readOutbound()) != null) {
            if (message instanceof ClientboundCustomPayloadPacket payload) {
                SpaceNetwork.transitStage(payload.getIdentifier(), payload.getData()).ifPresent(into::add);
            }
        }
    }
}
