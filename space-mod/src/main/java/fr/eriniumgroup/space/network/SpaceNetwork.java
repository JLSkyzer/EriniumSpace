package fr.eriniumgroup.space.network;

import net.minecraft.world.entity.Entity;
import fr.eriniumgroup.space.client.ClientGravity;
import java.util.Map;
import java.util.List;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.api.client.LocalEnvironment;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.client.ClientClock;
import fr.eriniumgroup.space.client.ClientView;
import fr.eriniumgroup.space.client.WorldPassage;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.Optional;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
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
 * Canal du moteur, version dans le nom du protocole. Le serveur envoie l'heure, ce que chaque joueur voit et les
 * passages d'un monde à un autre ; le client calcule lui-même les orbites et ne fait que demander, revérifié côté
 * serveur.
 */
public final class SpaceNetwork {
    private static final String PROTOCOL = "8";
    private static final ResourceLocation NAME = ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "main");
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(NAME, () -> PROTOCOL,
            PROTOCOL::equals, PROTOCOL::equals);
    private static final int MAX_REQUEST = 32 * 1024;
    private static long sequence;
    private static int viewIndex;
    private static int replyIndex;
    private static int transitIndex;
    private static int pressureIndex;
    private static int meteorIndex;
    private static int surroundingsIndex;
    private static int entityGravityIndex;

    public record Clock(long sequence, double time, double rate) {
    }

    public static final byte TRANSIT_START = 0;
    /** La téléportation suit : le client retient les écrans de chargement pour ce seul changement de monde. */
    public static final byte TRANSIT_SWAP = 1;
    public static final byte TRANSIT_ABORT = 2;
    /** Le déplacement est fait sans changement de monde : rien d'autre ne le dirait au client. */
    public static final byte TRANSIT_ARRIVED = 3;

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

    /**
     * Du client vers le serveur : veut-il connaître la pression autour de lui (son du vide), ou toutes les conditions
     * (affichage d'un mod).
     */
    public record Listen(boolean pressure, boolean environment) {
    }

    /** La part de la pesanteur terrestre d'une entité non vivante, pour que le client la fasse tomber de même. */
    public record EntityGravity(int entity, float ratio) {
    }

    /** Les conditions autour du joueur, à qui les a demandées. */
    public record Surroundings(LocalEnvironment environment) {
    }

    /**
     * La pression autour du joueur, seulement à qui l'a demandée et quand elle change.
     *
     * @param kpa    en kilopascals ; {@code NaN} : personne ne la dit
     * @param vacuum sous le seuil du vide du serveur
     */
    public record Pressure(float kpa, boolean vacuum) {
    }

    /** Une météorite en vol, pour sa traînée vue de loin ({@link MeteorCodec}). */
    public record MeteorMessage(byte[] meteor) {
    }

    private SpaceNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(Clock.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {
                    buffer.writeVarLong(message.sequence);
                    buffer.writeDouble(message.time);
                    buffer.writeDouble(message.rate);
                })
                .decoder(buffer -> new Clock(buffer.readVarLong(), buffer.readDouble(), buffer.readDouble()))
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientClock.receive(message.sequence, message.time, message.rate)))
                .add();
        transitIndex = id;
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
        CHANNEL.messageBuilder(Listen.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> {
                    buffer.writeBoolean(message.pressure);
                    buffer.writeBoolean(message.environment);
                })
                .decoder(buffer -> new Listen(buffer.readBoolean(), buffer.readBoolean()))
                .consumerMainThread((message, context) -> handled(context, () -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null && SpaceServer.get() != null) {
                        SpaceServer.get().listenToPressure(sender, message.pressure);
                        SpaceServer.get().listenToEnvironment(sender, message.environment);
                    }
                }))
                .add();
        pressureIndex = id;
        CHANNEL.messageBuilder(Pressure.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {
                    buffer.writeFloat(message.kpa);
                    buffer.writeBoolean(message.vacuum);
                })
                .decoder(buffer -> new Pressure(buffer.readFloat(), buffer.readBoolean()))
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientView.INSTANCE.pressure(message.kpa, message.vacuum)))
                .add();
        surroundingsIndex = id;
        CHANNEL.messageBuilder(Surroundings.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> write(buffer, message.environment))
                .decoder(buffer -> new Surroundings(read(buffer)))
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientView.INSTANCE.environment(message.environment)))
                .add();
        entityGravityIndex = id;
        CHANNEL.messageBuilder(EntityGravity.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {
                    buffer.writeVarInt(message.entity);
                    buffer.writeFloat(message.ratio);
                })
                .decoder(buffer -> new EntityGravity(buffer.readVarInt(), buffer.readFloat()))
                .consumerMainThread((message, context) -> handled(context,
                        () -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                                () -> () -> ClientGravity.set(message.entity, message.ratio))))
                .add();
        meteorIndex = id;
        CHANNEL.messageBuilder(MeteorMessage.class, id, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> buffer.writeByteArray(message.meteor))
                .decoder(buffer -> new MeteorMessage(buffer.readByteArray()))
                .consumerMainThread((message, context) -> handled(context,
                        () -> ClientView.INSTANCE.meteor(message.meteor)))
                .add();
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

    /** L'étape de passage que porte ce paquet, s'il en est une ; pour les essais. */
    public static Optional<Byte> transitStage(ResourceLocation channel, FriendlyByteBuf data) {
        FriendlyByteBuf copy = new FriendlyByteBuf(data.duplicate());
        return channel.equals(NAME) && copy.readableBytes() > 1 && copy.readUnsignedByte() == transitIndex
                ? Optional.of(copy.readByte()) : Optional.empty();
    }

    /** Le message de passage que porte ce paquet, s'il en est un : pour les essais. */
    public static Optional<Transit> transitMessage(ResourceLocation channel, FriendlyByteBuf data) {
        FriendlyByteBuf copy = new FriendlyByteBuf(data.duplicate());
        return channel.equals(NAME) && copy.readableBytes() > 1 && copy.readUnsignedByte() == transitIndex
                ? Optional.of(new Transit(copy.readByte(), copy.readResourceLocation(),
                        copy.readNullable(FriendlyByteBuf::readResourceLocation), copy.readNbt()))
                : Optional.empty();
    }

    private static Optional<byte[]> body(ResourceLocation channel, FriendlyByteBuf data, int index) {
        FriendlyByteBuf copy = new FriendlyByteBuf(data.duplicate());
        return channel.equals(NAME) && copy.readableBytes() > 0 && copy.readUnsignedByte() == index
                ? Optional.of(copy.readByteArray()) : Optional.empty();
    }

    public static void sendRequest(byte[] request) {
        CHANNEL.sendToServer(new Request(request));
    }

    /** L'annonce des conditions que porte ce paquet, s'il en est une ; pour les essais. */
    public static Optional<LocalEnvironment> surroundings(ResourceLocation channel, FriendlyByteBuf data) {
        FriendlyByteBuf copy = new FriendlyByteBuf(data.copy());
        return channel.equals(NAME) && copy.readableBytes() > 1 && copy.readUnsignedByte() == surroundingsIndex
                ? Optional.of(read(copy)) : Optional.empty();
    }

    /** La pesanteur d'entité que porte ce paquet, s'il en est une ; pour les essais. */
    public static Optional<EntityGravity> entityGravity(ResourceLocation channel, FriendlyByteBuf data) {
        FriendlyByteBuf copy = new FriendlyByteBuf(data.copy());
        return channel.equals(NAME) && copy.readableBytes() > 1 && copy.readUnsignedByte() == entityGravityIndex
                ? Optional.of(new EntityGravity(copy.readVarInt(), copy.readFloat())) : Optional.empty();
    }

    /** À tous ceux qui voient cette entité. */
    public static void sendEntityGravity(Entity entity, float ratio) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity), new EntityGravity(entity.getId(), ratio));
    }

    public static void sendEntityGravity(ServerPlayer player, Entity entity, float ratio) {
        send(player, new EntityGravity(entity.getId(), ratio));
    }

    private static void write(FriendlyByteBuf buffer, LocalEnvironment here) {
        buffer.writeDouble(here.gravity());
        buffer.writeDouble(here.pressureKpa());
        buffer.writeDouble(here.temperature());
        buffer.writeDouble(here.radiation());
        buffer.writeDouble(here.dose());
        for (Map<Id, Double> numbers : List.of(here.composition(), here.values())) {
            buffer.writeMap(numbers, (out, key) -> out.writeUtf(key.toString()), FriendlyByteBuf::writeDouble);
        }
    }

    private static LocalEnvironment read(FriendlyByteBuf buffer) {
        return new LocalEnvironment(buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                buffer.readDouble(), numbers(buffer), numbers(buffer));
    }

    private static Map<Id, Double> numbers(FriendlyByteBuf buffer) {
        return buffer.readMap(in -> Id.parse(in.readUtf()), FriendlyByteBuf::readDouble);
    }

    public static void sendListen(boolean pressure, boolean environment) {
        CHANNEL.sendToServer(new Listen(pressure, environment));
    }

    public static void sendSurroundings(ServerPlayer player, LocalEnvironment here) {
        send(player, new Surroundings(here));
    }

    public static void sendPressure(ServerPlayer player, float kpa, boolean vacuum) {
        send(player, new Pressure(kpa, vacuum));
    }

    /** La pression que porte ce paquet, s'il en est ; pour les essais. */
    public static Optional<Pressure> pressure(ResourceLocation channel, FriendlyByteBuf data) {
        FriendlyByteBuf copy = new FriendlyByteBuf(data.duplicate());
        return channel.equals(NAME) && copy.readableBytes() > 1 && copy.readUnsignedByte() == pressureIndex
                ? Optional.of(new Pressure(copy.readFloat(), copy.readBoolean())) : Optional.empty();
    }

    public static void sendMeteor(ServerPlayer player, byte[] meteor) {
        send(player, new MeteorMessage(meteor));
    }

    /** L'annonce de météorite que porte ce paquet, s'il en est une ; pour les essais. */
    public static Optional<byte[]> meteor(ResourceLocation channel, FriendlyByteBuf data) {
        return body(channel, data, meteorIndex);
    }

    private static void handled(Supplier<NetworkEvent.Context> context, Runnable action) {
        action.run();
        context.get().setPacketHandled(true);
    }

    public static void sendClock(ServerPlayer player, double time, double rate) {
        send(player, new Clock(++sequence, time, rate));
    }

    public static void broadcastClock(double time, double rate) {
        CHANNEL.send(PacketDistributor.ALL.noArg(), new Clock(++sequence, time, rate));
    }

    private static void send(ServerPlayer player, Object message) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }
}
