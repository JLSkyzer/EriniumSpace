package fr.eriniumgroup.space.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

final class TestPlayers {
    private TestPlayers() {
    }

    /** Un joueur avec un vrai canal réseau, ce que le joueur simulé du jeu n'a pas. */
    static ServerPlayer connected(GameTestHelper helper) {
        return connected(helper, UUID.randomUUID());
    }

    /** Le même avec l'identité donnée : ses données sauvegardées, s'il en a, sont lues comme à une vraie connexion. */
    static ServerPlayer connected(GameTestHelper helper, UUID id) {
        MinecraftServer server = helper.getLevel().getServer();
        // Un nom à chacun : les équipes de Minecraft se composent par nom.
        ServerPlayer player = new ServerPlayer(server, helper.getLevel(),
                new GameProfile(id, "t" + id.toString().substring(0, 8)));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player);
        return player;
    }
}
