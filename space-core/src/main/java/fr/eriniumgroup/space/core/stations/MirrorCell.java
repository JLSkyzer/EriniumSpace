package fr.eriniumgroup.space.core.stations;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Copie d'un cube de 16 blocs de côté : une palette d'états de blocs en texte, un indice par bloc, et les données des
 * blocs qui en ont, gardées telles quelles.
 */
public record MirrorCell(List<String> palette, short[] blocks, Map<Integer, byte[]> data) {
    public static final int VOLUME = 16 * 16 * 16;
    public static final String AIR = "minecraft:air";
    private static final int VERSION = 1;

    public MirrorCell {
        if (blocks.length != VOLUME) {
            throw new IllegalArgumentException("a cell has " + VOLUME + " blocks");
        }
        palette = List.copyOf(palette);
    }

    public static int index(int x, int y, int z) {
        return (y & 15) << 8 | (z & 15) << 4 | x & 15;
    }

    public String stateAt(int index) {
        return palette.get(blocks[index]);
    }

    public boolean isEmpty() {
        for (short block : blocks) {
            if (!palette.get(block).equals(AIR)) {
                return false;
            }
        }
        return true;
    }

    public byte[] encode() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            out.writeShort(palette.size());
            for (String state : palette) {
                out.writeUTF(state);
            }
            for (short block : blocks) {
                if (palette.size() > 256) {
                    out.writeShort(block);
                } else {
                    out.writeByte(block);
                }
            }
            out.writeInt(data.size());
            for (Map.Entry<Integer, byte[]> entry : data.entrySet()) {
                out.writeShort(entry.getKey());
                out.writeInt(entry.getValue().length);
                out.write(entry.getValue());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    /** @throws IllegalArgumentException si les octets ne sont pas une cellule entière et cohérente */
    public static MirrorCell decode(byte[] bytes) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int version = in.readByte();
            if (version != VERSION) {
                throw new IllegalArgumentException("unknown cell format " + version);
            }
            int size = in.readUnsignedShort();
            List<String> palette = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                palette.add(in.readUTF());
            }
            short[] blocks = new short[VOLUME];
            for (int i = 0; i < VOLUME; i++) {
                int block = size > 256 ? in.readUnsignedShort() : in.readUnsignedByte();
                if (block >= size) {
                    throw new IllegalArgumentException("block outside the palette");
                }
                blocks[i] = (short) block;
            }
            int count = in.readInt();
            Map<Integer, byte[]> data = new LinkedHashMap<>();
            for (int i = 0; i < count; i++) {
                int at = in.readUnsignedShort();
                int length = in.readInt();
                if (at >= VOLUME || length < 0 || length > bytes.length) {
                    throw new IllegalArgumentException("damaged block data");
                }
                byte[] value = new byte[length];
                in.readFully(value);
                data.put(at, value);
            }
            return new MirrorCell(palette, blocks, data);
        } catch (IOException e) {
            throw new IllegalArgumentException("truncated cell", e);
        }
    }
}
