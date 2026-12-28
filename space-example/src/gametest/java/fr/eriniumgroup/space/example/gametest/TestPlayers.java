package fr.eriniumgroup.space.example.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import java.util.function.Consumer;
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
        return connected(helper, wire -> {
        });
    }

    /** Le même, et ce canal : ce que le serveur envoie à ce joueur y reste, pour qui veut le lire. */
    static ServerPlayer connected(GameTestHelper helper, Consumer<EmbeddedChannel> kept) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID id = UUID.randomUUID();
        // Un nom à chacun : les équipes de Minecraft se composent par nom.
        ServerPlayer player = new ServerPlayer(server, helper.getLevel(),
                new GameProfile(id, "t" + id.toString().substring(0, 8)));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        kept.accept(new EmbeddedChannel(connection));
        server.getPlayerList().placeNewPlayer(connection, player);
        return player;
    }
}
