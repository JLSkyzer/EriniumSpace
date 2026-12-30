package fr.eriniumgroup.space.network;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

/**
 * L'annonce des météorites en vol : une apparition avec tout ce qu'il faut pour la dessiner, des positions de temps en
 * temps, une disparition.
 */
public final class MeteorCodec {
    public static final byte APPEAR = 0;
    public static final byte MOVE = 1;
    public static final byte GONE = 2;

    /** {@code kind}, {@code dimension} et {@code data} ne sont là qu'à l'apparition. */
    public record Message(byte stage, UUID id, @Nullable Id kind, @Nullable Id dimension, Vec3d position, Vec3d velocity,
            long tick, double radius, @Nullable CompoundTag data) {
    }

    private MeteorCodec() {
    }

    public static byte[] appear(UUID id, Id kind, Id dimension, Vec3d position, Vec3d velocity, long tick,
            double radius, CompoundTag data) {
        FriendlyByteBuf buffer = header(APPEAR, id);
        buffer.writeUtf(kind.toString());
        buffer.writeUtf(dimension.toString());
        motion(buffer, position, velocity, tick, radius);
        buffer.writeNbt(data);
        return bytes(buffer);
    }

    public static byte[] move(UUID id, Vec3d position, Vec3d velocity, long tick, double radius) {
        FriendlyByteBuf buffer = header(MOVE, id);
        motion(buffer, position, velocity, tick, radius);
        return bytes(buffer);
    }

    public static byte[] gone(UUID id) {
        return bytes(header(GONE, id));
    }

    /** @throws RuntimeException si les octets ne se lisent pas */
    public static Message read(byte[] bytes) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        byte stage = buffer.readByte();
        UUID id = buffer.readUUID();
        if (stage == GONE) {
            return new Message(stage, id, null, null, Vec3d.ZERO, Vec3d.ZERO, 0, 0, null);
        }
        Id kind = null;
        Id dimension = null;
        if (stage == APPEAR) {
            kind = Id.parse(buffer.readUtf());
            dimension = Id.parse(buffer.readUtf());
        }
        Vec3d position = new Vec3d(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        Vec3d velocity = new Vec3d(buffer.readFloat(), buffer.readFloat(), buffer.readFloat());
        long tick = buffer.readVarLong();
        float radius = buffer.readFloat();
        CompoundTag data = stage == APPEAR ? buffer.readAnySizeNbt() : null;
        return new Message(stage, id, kind, dimension, position, velocity, tick, radius, data);
    }

    private static FriendlyByteBuf header(byte stage, UUID id) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        buffer.writeByte(stage);
        buffer.writeUUID(id);
        return buffer;
    }

    private static void motion(FriendlyByteBuf buffer, Vec3d position, Vec3d velocity, long tick, double radius) {
        buffer.writeDouble(position.x());
        buffer.writeDouble(position.y());
        buffer.writeDouble(position.z());
        buffer.writeFloat((float) velocity.x());
        buffer.writeFloat((float) velocity.y());
        buffer.writeFloat((float) velocity.z());
        buffer.writeVarLong(tick);
        buffer.writeFloat((float) radius);
    }

    private static byte[] bytes(FriendlyByteBuf buffer) {
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }
}
