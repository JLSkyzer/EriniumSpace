package fr.eriniumgroup.space.example.network;

import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.client.MapScreen;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Le seul paquet de l'exemple : le serveur dit d'ouvrir la carte d'une navette. La carte demande ensuite ses
 * destinations et son départ au moteur, par l'API cliente.
 */
public final class ExampleNetwork {
    private static final String PROTOCOL = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(EriniumSpaceExample.ID, "main"), () -> PROTOCOL, PROTOCOL::equals,
            PROTOCOL::equals);

    private ExampleNetwork() {
    }

    private record OpenMap(UUID vessel) {
    }

    public static void register() {
        CHANNEL.registerMessage(0, OpenMap.class, (message, buffer) -> buffer.writeUUID(message.vessel()),
                buffer -> new OpenMap(buffer.readUUID()), ExampleNetwork::open,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    private static void open(OpenMap message, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> MapScreen.open(message.vessel())));
        context.get().setPacketHandled(true);
    }

    /** Faux pour un joueur dont le client n'a pas l'exemple : rien à lui montrer. */
    public static boolean reaches(ServerPlayer player) {
        return player.connection != null && CHANNEL.isRemotePresent(player.connection.connection);
    }

    public static void openMap(ServerPlayer player, UUID vessel) {
        if (reaches(player)) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new OpenMap(vessel));
        }
    }
}
