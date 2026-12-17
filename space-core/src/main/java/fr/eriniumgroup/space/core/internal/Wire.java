package fr.eriniumgroup.space.core.internal;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;
import java.util.function.ToIntFunction;

/** La forme écrite des valeurs du cœur, commune aux registres de véhicules, d'objets et de régions. */
public final class Wire {
    /** Une longueur au-delà de laquelle un enregistrement est forcément abîmé. */
    private static final int MAX_BLOB = 1 << 24;

    private Wire() {
    }

    @FunctionalInterface
    public interface Writing {
        void write(DataOutputStream out) throws IOException;
    }

    @FunctionalInterface
    public interface Reading<T> {
        T read(DataInputStream in) throws IOException;
    }

    public static byte[] bytes(Writing writing) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            writing.write(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    public static <T> T read(byte[] bytes, Reading<T> reading) throws IOException {
        return reading.read(new DataInputStream(new ByteArrayInputStream(bytes)));
    }

    public static void uuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    public static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    public static void id(DataOutputStream out, Id id) throws IOException {
        text(out, id.toString());
    }

    public static Id id(DataInputStream in) throws IOException {
        return Id.parse(text(in));
    }

    /** Sans la limite de 65 535 octets de {@code writeUTF} : les paramètres de mod peuvent être longs. */
    public static void text(DataOutputStream out, String text) throws IOException {
        blob(out, text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static String text(DataInputStream in) throws IOException {
        return new String(blob(in), java.nio.charset.StandardCharsets.UTF_8);
    }

    public static void blob(DataOutputStream out, byte[] bytes) throws IOException {
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    public static byte[] blob(DataInputStream in) throws IOException {
        int length = in.readInt();
        // Tout se lit depuis un tableau en mémoire : ce qui reste est connu, et rien n'est alloué au-delà.
        if (length < 0 || length > MAX_BLOB || length > in.available()) {
            throw new IOException("invalid length " + length);
        }
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return bytes;
    }

    public static void data(DataOutputStream out, Blob data) throws IOException {
        out.writeInt(data.version());
        blob(out, data.bytes());
    }

    public static Blob data(DataInputStream in) throws IOException {
        return new Blob(in.readInt(), blob(in));
    }

    public static void label(DataOutputStream out, Label label) throws IOException {
        text(out, label.key());
        text(out, label.fallback());
    }

    public static Label label(DataInputStream in) throws IOException {
        return new Label(text(in), text(in));
    }

    public static void owner(DataOutputStream out, Owner owner) throws IOException {
        out.writeBoolean(owner != null);
        if (owner != null) {
            id(out, owner.provider());
            text(out, owner.key());
        }
    }

    public static Owner owner(DataInputStream in) throws IOException {
        return in.readBoolean() ? new Owner(id(in), text(in)) : null;
    }

    public static void vec(DataOutputStream out, Vec3d v) throws IOException {
        out.writeDouble(v.x());
        out.writeDouble(v.y());
        out.writeDouble(v.z());
    }

    public static Vec3d vec(DataInputStream in) throws IOException {
        return new Vec3d(in.readDouble(), in.readDouble(), in.readDouble());
    }

    public static void quat(DataOutputStream out, Quat q) throws IOException {
        out.writeDouble(q.x());
        out.writeDouble(q.y());
        out.writeDouble(q.z());
        out.writeDouble(q.w());
    }

    public static Quat quat(DataInputStream in) throws IOException {
        return new Quat(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble());
    }

    public static void spacePos(DataOutputStream out, SpacePos pos) throws IOException {
        id(out, pos.system());
        out.writeLong(pos.x());
        out.writeLong(pos.y());
        out.writeLong(pos.z());
        out.writeDouble(pos.dx());
        out.writeDouble(pos.dy());
        out.writeDouble(pos.dz());
    }

    public static SpacePos spacePos(DataInputStream in) throws IOException {
        return new SpacePos(id(in), in.readLong(), in.readLong(), in.readLong(), in.readDouble(), in.readDouble(),
                in.readDouble());
    }

    public static void pose(DataOutputStream out, Pose pose) throws IOException {
        spacePos(out, pose.position());
        quat(out, pose.orientation());
        vec(out, pose.velocity());
        vec(out, pose.angularVelocity());
    }

    public static Pose pose(DataInputStream in) throws IOException {
        return new Pose(spacePos(in), quat(in), vec(in), vec(in));
    }

    public static void worldPos(DataOutputStream out, WorldPos pos) throws IOException {
        id(out, pos.dimension());
        vec(out, pos.position());
        quat(out, pos.orientation());
    }

    public static WorldPos worldPos(DataInputStream in) throws IOException {
        return new WorldPos(id(in), vec(in), quat(in));
    }

    /**
     * @param lawVersion la version actuelle d'une loi de mouvement : un mouvement écrit « à la version actuelle » reçoit
     *                   son numéro, pour être converti quand la loi changera
     */
    public static void anchor(DataOutputStream out, Anchor anchor, ToIntFunction<Id> lawVersion) throws IOException {
        id(out, anchor.around().kind());
        text(out, anchor.around().key());
        Motion motion = anchor.motion();
        id(out, motion.type());
        text(out, motion.params());
        out.writeInt(motion.version() == Motion.CURRENT ? lawVersion.applyAsInt(motion.type()) : motion.version());
    }

    public static Anchor anchor(DataInputStream in) throws IOException {
        Ref around = new Ref(id(in), text(in));
        return new Anchor(around, new Motion(id(in), text(in), in.readInt()));
    }

    public static void box(DataOutputStream out, Box box) throws IOException {
        out.writeInt(box.minX());
        out.writeInt(box.minY());
        out.writeInt(box.minZ());
        out.writeInt(box.maxX());
        out.writeInt(box.maxY());
        out.writeInt(box.maxZ());
    }

    public static Box box(DataInputStream in) throws IOException {
        return new Box(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt());
    }
}
