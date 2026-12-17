package fr.eriniumgroup.space.network;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.client.ClientUniverse;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Anchor;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.server.Definitions;
import fr.eriniumgroup.space.server.SpaceServer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Canal du mod, version dans le nom du protocole. Tout va du serveur vers le client : les définitions à la
 * connexion et à chaque rechargement, puis l'heure. Le client calcule lui-même les orbites.
 */
public final class SpaceNetwork {
    private static final String PROTOCOL = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);
    private static long sequence;

    /** Début d'un jeu de définitions ; {@code enabled} faux : le serveur a coupé le mod. */
    public record DefinitionsStart(boolean enabled) {
    }

    public record DefinitionsBody(String id, byte[] json) {
    }

    public record DefinitionsEnd() {
    }

    public record Clock(long sequence, double time, double rate) {
    }

    public record Viewpoint(String body, OrbitElements orbit) {
    }

    private SpaceNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(DefinitionsStart.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> buffer.writeBoolean(message.enabled))
                .decoder(buffer -> new DefinitionsStart(buffer.readBoolean()))
                .consumerMainThread((message, context) -> handled(context, () -> ClientUniverse.begin(message.enabled)))
                .add();
        CHANNEL.messageBuilder(DefinitionsBody.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {
                    buffer.writeUtf(message.id);
                    buffer.writeByteArray(message.json);
                })
                .decoder(buffer -> new DefinitionsBody(buffer.readUtf(), buffer.readByteArray()))
                .consumerMainThread((message, context) -> handled(context, () -> ClientUniverse.body(
                        Id.parse(message.id), new String(message.json, StandardCharsets.UTF_8))))
                .add();
        CHANNEL.messageBuilder(DefinitionsEnd.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((DefinitionsEnd message, FriendlyByteBuf buffer) -> {
                })
                .decoder(buffer -> new DefinitionsEnd())
                .consumerMainThread((message, context) -> handled(context, ClientUniverse::end))
                .add();
        CHANNEL.messageBuilder(Clock.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {
                    buffer.writeVarLong(message.sequence);
                    buffer.writeDouble(message.time);
                    buffer.writeDouble(message.rate);
                })
                .decoder(buffer -> new Clock(buffer.readVarLong(), buffer.readDouble(), buffer.readDouble()))
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientUniverse.clock(message.sequence, message.time, message.rate)))
                .add();
        CHANNEL.messageBuilder(Viewpoint.class, id, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SpaceNetwork::encodeViewpoint)
                .decoder(SpaceNetwork::decodeViewpoint)
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientUniverse.viewpoint(new Anchor(Id.parse(message.body), message.orbit))))
                .add();
    }

    private static void encodeViewpoint(Viewpoint message, FriendlyByteBuf buffer) {
        OrbitElements orbit = message.orbit;
        buffer.writeUtf(message.body);
        buffer.writeDouble(orbit.semiMajorAxis());
        buffer.writeDouble(orbit.eccentricity());
        buffer.writeDouble(orbit.inclination());
        buffer.writeDouble(orbit.ascendingNode());
        buffer.writeDouble(orbit.argumentOfPeriapsis());
        buffer.writeDouble(orbit.meanAnomalyAtEpoch());
        buffer.writeDouble(orbit.period());
    }

    private static Viewpoint decodeViewpoint(FriendlyByteBuf buffer) {
        return new Viewpoint(buffer.readUtf(), new OrbitElements(buffer.readDouble(), buffer.readDouble(),
                buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                buffer.readDouble()));
    }

    public static void sendViewpoint(ServerPlayer player, Anchor anchor) {
        send(player, new Viewpoint(anchor.body().toString(), anchor.orbit()));
    }

    private static void handled(Supplier<NetworkEvent.Context> context, Runnable action) {
        action.run();
        context.get().setPacketHandled(true);
    }

    /** {@code space} nul quand le mod est coupé : le client doit le savoir et ne rien dessiner. */
    public static void sendDefinitions(ServerPlayer player, @Nullable SpaceServer space) {
        send(player, new DefinitionsStart(space != null));
        if (space != null) {
            for (Map.Entry<Id, String> body : Definitions.bodyJson().entrySet()) {
                send(player, new DefinitionsBody(body.getKey().toString(),
                        body.getValue().getBytes(StandardCharsets.UTF_8)));
            }
        }
        send(player, new DefinitionsEnd());
        if (space != null) {
            send(player, new Clock(++sequence, space.simulation().clock().time(), space.simulation().clock().rate()));
        }
    }

    public static void broadcastClock(double time, double rate) {
        CHANNEL.send(PacketDistributor.ALL.noArg(), new Clock(++sequence, time, rate));
    }

    private static void send(ServerPlayer player, Object message) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }
}
