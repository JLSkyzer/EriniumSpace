package fr.eriniumgroup.space.network;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.client.ClientUniverse;
import fr.eriniumgroup.space.client.ClientView;
import fr.eriniumgroup.space.client.MapScreen;
import fr.eriniumgroup.space.client.WorldPassage;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.legacy.vessels.Destination;
import fr.eriniumgroup.space.core.legacy.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.server.Definitions;
import fr.eriniumgroup.space.server.SpaceServer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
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
 * Canal du mod, version dans le nom du protocole. Le serveur envoie les définitions, l'heure et les points de vue ;
 * le client calcule lui-même les orbites et ne fait que demander un cap, revérifié côté serveur.
 */
public final class SpaceNetwork {
    private static final String PROTOCOL = "2";
    private static final ResourceLocation NAME = ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "main");
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(NAME, () -> PROTOCOL,
            PROTOCOL::equals, PROTOCOL::equals);
    /** Le voile demandé pour les entrées et sorties d'atmosphère ; qui le déclare côté client les dessine. */
    public static final Id ATMOSPHERE_VEIL = new Id(EriniumSpace.ID, "atmosphere");
    private static final int MAX_REQUEST = 32 * 1024;
    private static long sequence;
    private static int viewIndex;
    private static int replyIndex;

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

    public record Flying(Vessel.Voyage voyage) {
    }

    /** Une destination de la carte ; {@code seconds} : durée réelle du trajet depuis la navette. */
    public record MapEntry(Destination target, Component label, int seconds, boolean current) {
    }

    public record MapZone(String name, String body) {
    }

    public record OpenMap(List<MapEntry> entries, List<MapZone> zones) {
    }

    /** Un petit objet du ciel : astéroïde proche, comète ou épave signalée. */
    public record SkyObject(byte kind, int size, Anchor anchor) {
        public static final byte ASTEROID = 0;
        public static final byte COMET = 1;
        public static final byte WRECK = 2;
    }

    public record Sky(List<SkyObject> objects) {
    }

    /** Du client vers le serveur : le propriétaire choisit un cap. */
    public record Travel(Destination target) {
    }

    public static final byte TRANSIT_START = 0;
    /** La téléportation suit : le client retient les écrans de chargement pour ce seul changement de monde. */
    public static final byte TRANSIT_SWAP = 1;
    public static final byte TRANSIT_ABORT = 2;

    /** {@code effect} : le voile demandé, nul pour les écrans du jeu. */
    public record Transit(byte stage, ResourceLocation dimension, @Nullable ResourceLocation effect,
            CompoundTag data) {
    }

    /** Ce qui a changé de ce que ce joueur voit. */
    public record View(byte[] changes) {
    }

    /** Du client vers le serveur : des destinations, ou un départ. */
    public record Request(byte[] request) {
    }

    public record Reply(byte[] reply) {
    }

    public record StationView(UUID id, String name, Anchor anchor, byte[] silhouette) {
    }

    public record Stations(List<StationView> stations) {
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
        CHANNEL.messageBuilder(Viewpoint.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SpaceNetwork::encodeViewpoint)
                .decoder(SpaceNetwork::decodeViewpoint)
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientUniverse.viewpoint(new Anchor(Id.parse(message.body), message.orbit))))
                .add();
        CHANNEL.messageBuilder(Stations.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SpaceNetwork::encodeStations)
                .decoder(SpaceNetwork::decodeStations)
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientUniverse.stations(message.stations)))
                .add();
        CHANNEL.messageBuilder(Flying.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SpaceNetwork::encodeFlying)
                .decoder(SpaceNetwork::decodeFlying)
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientUniverse.flying(message.voyage)))
                .add();
        CHANNEL.messageBuilder(OpenMap.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {
                    buffer.writeCollection(message.entries, (out, entry) -> {
                        write(out, entry.target);
                        out.writeComponent(entry.label);
                        out.writeVarInt(entry.seconds);
                        out.writeBoolean(entry.current);
                    });
                    buffer.writeCollection(message.zones, (out, zone) -> {
                        out.writeUtf(zone.name);
                        out.writeUtf(zone.body);
                    });
                })
                .decoder(buffer -> new OpenMap(buffer.readList(
                        in -> new MapEntry(read(in), in.readComponent(), in.readVarInt(), in.readBoolean())),
                        buffer.readList(in -> new MapZone(in.readUtf(), in.readUtf()))))
                .consumerMainThread((message, context) -> handled(context,
                        () -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                                () -> () -> MapScreen.open(message.entries, message.zones))))
                .add();
        CHANNEL.messageBuilder(Sky.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> buffer.writeCollection(message.objects, (out, object) -> {
                    out.writeByte(object.kind);
                    out.writeVarInt(object.size);
                    write(out, object.anchor);
                }))
                .decoder(buffer -> new Sky(buffer.readList(
                        in -> new SkyObject(in.readByte(), in.readVarInt(), readAnchor(in)))))
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientUniverse.sky(message.objects)))
                .add();
        CHANNEL.messageBuilder(Transit.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {
                    buffer.writeByte(message.stage);
                    buffer.writeResourceLocation(message.dimension);
                    buffer.writeNullable(message.effect, FriendlyByteBuf::writeResourceLocation);
                    buffer.writeNbt(message.data);
                })
                .decoder(buffer -> new Transit(buffer.readByte(), buffer.readResourceLocation(),
                        buffer.readNullable(FriendlyByteBuf::readResourceLocation), buffer.readNbt()))
                .consumerMainThread((message, context) -> handled(context,
                        () -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> WorldPassage.receive(
                                message.stage, message.dimension, message.effect, message.data))))
                .add();
        viewIndex = id;
        CHANNEL.messageBuilder(View.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> buffer.writeByteArray(message.changes))
                .decoder(buffer -> new View(buffer.readByteArray()))
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientView.INSTANCE.receive(message.changes)))
                .add();
        replyIndex = id;
        CHANNEL.messageBuilder(Reply.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> buffer.writeByteArray(message.reply))
                .decoder(buffer -> new Reply(buffer.readByteArray()))
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientView.INSTANCE.reply(message.reply)))
                .add();
        CHANNEL.messageBuilder(Request.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> buffer.writeByteArray(message.request))
                .decoder(buffer -> new Request(buffer.readByteArray(MAX_REQUEST)))
                .consumerMainThread((message, context) -> handled(context, () -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null && SpaceServer.get() != null) {
                        SpaceServer.guard("request", () -> SpaceServer.get().handleRequest(sender, message.request));
                    }
                }))
                .add();
        CHANNEL.messageBuilder(Travel.class, id, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> write(buffer, message.target))
                .decoder(buffer -> new Travel(read(buffer)))
                .consumerMainThread((message, context) -> handled(context, () -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null && SpaceServer.get() != null) {
                        SpaceServer.guard("travel", () -> SpaceServer.get().shuttles().travel(sender, message.target));
                    }
                }))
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

    private static void write(FriendlyByteBuf buffer, Anchor anchor) {
        encodeViewpoint(new Viewpoint(anchor.body().toString(), anchor.orbit()), buffer);
    }

    private static Anchor readAnchor(FriendlyByteBuf buffer) {
        Viewpoint at = decodeViewpoint(buffer);
        return new Anchor(Id.parse(at.body), at.orbit);
    }

    public static void sendViewpoint(ServerPlayer player, Anchor anchor) {
        send(player, new Viewpoint(anchor.body().toString(), anchor.orbit()));
    }

    private static void encodeStations(Stations message, FriendlyByteBuf buffer) {
        buffer.writeCollection(message.stations, (out, station) -> {
            out.writeUUID(station.id);
            out.writeUtf(station.name);
            encodeViewpoint(new Viewpoint(station.anchor.body().toString(), station.anchor.orbit()), out);
            out.writeByteArray(station.silhouette);
        });
    }

    private static Stations decodeStations(FriendlyByteBuf buffer) {
        return new Stations(buffer.readList(in -> {
            UUID id = in.readUUID();
            String name = in.readUtf();
            Viewpoint at = decodeViewpoint(in);
            return new StationView(id, name, new Anchor(Id.parse(at.body), at.orbit), in.readByteArray(1 << 16));
        }));
    }

    public static void sendStations(ServerPlayer player, List<StationView> stations) {
        send(player, new Stations(stations));
    }

    private static void write(FriendlyByteBuf buffer, Destination destination) {
        if (destination instanceof Destination.Orbit orbit) {
            buffer.writeByte(0);
            buffer.writeUtf(orbit.body().toString());
        } else if (destination instanceof Destination.Dock dock) {
            buffer.writeByte(1);
            buffer.writeUUID(dock.station());
        } else {
            buffer.writeByte(2);
            buffer.writeUtf(((Destination.Site) destination).key());
        }
    }

    private static Destination read(FriendlyByteBuf buffer) {
        return switch (buffer.readByte()) {
            case 0 -> new Destination.Orbit(Id.parse(buffer.readUtf()));
            case 1 -> new Destination.Dock(buffer.readUUID());
            default -> new Destination.Site(buffer.readUtf());
        };
    }

    private static void write(FriendlyByteBuf buffer, SpacePos pos) {
        buffer.writeLong(pos.x());
        buffer.writeLong(pos.y());
        buffer.writeLong(pos.z());
    }

    private static SpacePos readPos(FriendlyByteBuf buffer) {
        return new SpacePos(buffer.readLong(), buffer.readLong(), buffer.readLong());
    }

    private static void encodeFlying(Flying message, FriendlyByteBuf buffer) {
        Vessel.Voyage voyage = message.voyage;
        write(buffer, voyage.to());
        buffer.writeDouble(voyage.departure());
        buffer.writeDouble(voyage.arrival());
        write(buffer, voyage.start());
        write(buffer, voyage.end());
    }

    private static Flying decodeFlying(FriendlyByteBuf buffer) {
        return new Flying(new Vessel.Voyage(read(buffer), buffer.readDouble(), buffer.readDouble(), readPos(buffer),
                readPos(buffer)));
    }

    public static void sendViewpoint(ServerPlayer player, Vessel.Voyage voyage) {
        send(player, new Flying(voyage));
    }

    public static void openMap(ServerPlayer player, List<MapEntry> entries, List<MapZone> zones) {
        send(player, new OpenMap(entries, zones));
    }

    public static void sendSky(ServerPlayer player, List<SkyObject> objects) {
        send(player, new Sky(objects));
    }

    /** Le client de ce joueur a le canal du mod : il saura masquer un changement de monde. */
    public static boolean reaches(ServerPlayer player) {
        return CHANNEL.isRemotePresent(player.connection.connection);
    }

    public static void transit(ServerPlayer player, byte stage, ResourceLocation dimension,
            @Nullable ResourceLocation effect, CompoundTag data) {
        send(player, new Transit(stage, dimension, effect, data));
    }

    public static void sendView(ServerPlayer player, byte[] changes) {
        send(player, new View(changes));
    }

    public static void sendReply(ServerPlayer player, byte[] reply) {
        send(player, new Reply(reply));
    }

    /** Les différences que porte ce paquet, s'il en est ; pour les essais, qui lisent le canal d'un joueur. */
    public static Optional<byte[]> view(ResourceLocation channel, FriendlyByteBuf data) {
        return body(channel, data, viewIndex);
    }

    public static Optional<byte[]> reply(ResourceLocation channel, FriendlyByteBuf data) {
        return body(channel, data, replyIndex);
    }

    private static Optional<byte[]> body(ResourceLocation channel, FriendlyByteBuf data, int index) {
        FriendlyByteBuf copy = new FriendlyByteBuf(data.duplicate());
        return channel.equals(NAME) && copy.readableBytes() > 0 && copy.readUnsignedByte() == index
                ? Optional.of(copy.readByteArray()) : Optional.empty();
    }

    public static void sendRequest(byte[] request) {
        CHANNEL.sendToServer(new Request(request));
    }

    public static void requestTravel(Destination target) {
        CHANNEL.sendToServer(new Travel(target));
    }

    private static void handled(Supplier<NetworkEvent.Context> context, Runnable action) {
        action.run();
        context.get().setPacketHandled(true);
    }

    /** {@code space} nul quand le mod est coupé : le client doit le savoir et ne rien dessiner. */
    public static void sendDefinitions(ServerPlayer player, @Nullable SpaceServer space) {
        send(player, new DefinitionsStart(space != null));
        if (space != null) {
            for (Map.Entry<Id, String> body : space.visibleDefinitions(player).entrySet()) {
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
