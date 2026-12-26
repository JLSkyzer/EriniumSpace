package fr.eriniumgroup.space.server.structures;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

/** Les données de Minecraft (NBT) d'un plan : écrites en octets, lues avec une borne. */
final class Nbts {
    /** Ce qu'une lecture de données d'un bloc ou d'une entité peut consommer : plus que la limite du plan, pour la marge. */
    private static final long QUOTA = 4L << 20;

    private Nbts() {
    }

    static byte[] bytes(CompoundTag tag) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            NbtIo.write(tag, new DataOutputStream(out));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    /** @throws IllegalArgumentException si ce ne sont pas des données lisibles */
    static CompoundTag tag(byte[] bytes) {
        if (bytes.length == 0) {
            return new CompoundTag();
        }
        try {
            return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes)), new NbtAccounter(QUOTA));
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("unreadable data: " + e.getMessage(), e);
        }
    }

    /** Une structure de Minecraft, compressée ou non, lue sans dépasser {@code limit} octets une fois dépliée. */
    static CompoundTag read(InputStream in, long limit) throws IOException {
        // Un fichier de structure est d'ordinaire en gzip ; un fichier non compressé est accepté aussi.
        java.io.PushbackInputStream pushback = new java.io.PushbackInputStream(in, 2);
        int first = pushback.read();
        int second = first < 0 ? -1 : pushback.read();
        if (second >= 0) {
            pushback.unread(second);
        }
        if (first >= 0) {
            pushback.unread(first);
        }
        InputStream source = first == 0x1F && second == 0x8B ? new java.util.zip.GZIPInputStream(pushback) : pushback;
        InputStream bounded = new InputStream() {
            private long left = limit;

            @Override
            public int read() throws IOException {
                if (left <= 0) {
                    if (source.read() >= 0) {
                        throw new IOException("the structure is larger than " + limit + " bytes once unpacked");
                    }
                    return -1;
                }
                int value = source.read();
                if (value >= 0) {
                    left--;
                }
                return value;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                if (left <= 0) {
                    // Un flux qui finit pile à la limite est permis : on ne le sait qu'en lisant un octet de plus.
                    int more = source.read();
                    if (more >= 0) {
                        throw new IOException("the structure is larger than " + limit + " bytes once unpacked");
                    }
                    return -1;
                }
                int count = source.read(buffer, offset, (int) Math.min(length, left));
                if (count > 0) {
                    left -= count;
                }
                return count;
            }
        };
        return NbtIo.read(new DataInputStream(bounded), new NbtAccounter(limit));
    }

    /** Retire récursivement l'identité d'une entité et de ses passagers : une copie en recevra une neuve. */
    static void forgetIdentity(CompoundTag entity) {
        entity.remove("UUID");
        entity.remove("Pos");
        if (entity.contains("Passengers", Tag.TAG_LIST)) {
            ListTag passengers = entity.getList("Passengers", Tag.TAG_COMPOUND);
            for (int i = 0; i < passengers.size(); i++) {
                forgetIdentity(passengers.getCompound(i));
            }
        }
    }
}
