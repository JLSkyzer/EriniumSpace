package fr.eriniumgroup.space.core.storage;

import static java.nio.charset.StandardCharsets.UTF_8;

import fr.eriniumgroup.space.core.Notice;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** Format d'un fichier : en-tête, puis des enregistrements compressés, chacun avec sa somme de contrôle. */
final class ShardCodec {
    private static final int MAGIC = 0x45535243;
    private static final int VERSION = 1;

    /** Ce qui a pu être lu ; {@code damaged} dit, s'il n'est pas nul, ce qui n'a pas pu l'être. */
    record Decoded(Map<String, byte[]> records, Notice damaged) {
    }

    private ShardCodec() {
    }

    static byte[] encode(Map<String, byte[]> records) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(MAGIC);
        out.writeShort(VERSION);
        out.writeInt(records.size());
        for (Map.Entry<String, byte[]> record : records.entrySet()) {
            byte[] packed = deflate(record.getValue());
            out.writeUTF(record.getKey());
            out.writeInt(packed.length);
            out.writeInt(crc(record.getKey(), packed));
            out.write(packed);
        }
        return bytes.toByteArray();
    }

    static Decoded decode(byte[] file) {
        Map<String, byte[]> records = new TreeMap<>();
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(file));
        try {
            if (in.readInt() != MAGIC) {
                return new Decoded(records, Notice.of("data.shard.header", "unknown header"));
            }
            int version = in.readShort();
            if (version > VERSION) {
                // Pas un fichier abîmé : le mettre de côté viderait un monde ouvert avec une version ancienne.
                throw new IllegalStateException("written by a newer version of the mod (format " + version + ")");
            }
            if (version != VERSION) {
                return new Decoded(records, Notice.of("data.shard.header", "unknown header"));
            }
            int count = in.readInt();
            Notice damaged = null;
            for (int i = 0; i < count; i++) {
                String id = in.readUTF();
                int length = in.readInt();
                int expected = in.readInt();
                if (length < 0 || length > in.available()) {
                    return new Decoded(records,
                            Notice.of("data.shard.truncated", "truncated after %1$s record(s)", records.size()));
                }
                byte[] packed = in.readNBytes(length);
                if (crc(id, packed) != expected) {
                    damaged = Notice.of("data.shard.record", "damaged record '%1$s'", id);
                    continue;
                }
                records.put(id, inflate(packed));
            }
            if (in.available() > 0) {
                damaged = Notice.of("data.shard.extra", "unexpected data after the last record");
            }
            return new Decoded(records, damaged);
        } catch (IOException e) {
            return new Decoded(records, Notice.of("data.shard.unreadable", "unreadable after %1$s record(s): %2$s",
                    records.size(), e.getMessage()));
        }
    }

    private static int crc(String id, byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(id.getBytes(UTF_8));
        crc.update(data);
        return (int) crc.getValue();
    }

    private static byte[] deflate(byte[] data) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DeflaterOutputStream out = new DeflaterOutputStream(bytes)) {
            out.write(data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static byte[] inflate(byte[] data) throws IOException {
        try (InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(data))) {
            return in.readAllBytes();
        }
    }
}
