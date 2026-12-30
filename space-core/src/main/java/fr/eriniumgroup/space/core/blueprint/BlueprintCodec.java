package fr.eriniumgroup.space.core.blueprint;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Le fichier d'un plan, {@code .bp}. Versionné, vérifié, et lu sans jamais faire confiance à ce qu'il annonce.
 *
 * <p><b>Forme (version {@value #FORMAT}).</b> Un en-tête non compressé : {@code "ESBP"}, la version, la taille en x, y, z,
 * la version des données de Minecraft, la longueur du corps ; puis le corps, compressé (gzip) ; puis le CRC-32 de tout ce
 * qui précède. Le corps dit, avec des entiers à longueur variable : la palette, les indices des places en séries, les
 * données des blocs (places par écarts), les entités, les ancres, ce que l'auteur dit du plan. Deux plans égaux s'écrivent
 * par les mêmes octets.
 *
 * <p><b>Lecture.</b> Le volume est lu dans l'en-tête et borné <em>avant toute allocation</em> ; la longueur du corps doit
 * être exactement celle du fichier et le CRC juste, avant même de décompresser ; le corps décompressé a une taille maximale
 * (une bombe de décompression est refusée sans être dépliée) ; chaque nombre lu qui commande une allocation est borné par
 * ce qu'il reste à lire ; ce qui est lu passe ensuite par les vérifications de {@link Blueprint}. Un fichier tronqué,
 * altéré, trop grand, écrit par une version plus récente ou construit pour nuire est refusé par une
 * {@link IllegalArgumentException} qui dit pourquoi, jamais par une autre exception.
 */
public final class BlueprintCodec {
    /** Un plan qui annonce plus de places que la limite donnée : refusé avant toute allocation. */
    public static final class TooBig extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        /**
         * Construit un refus.
         *
         * @param message ce que le plan annonce et ce qu'on accepte
         */
        TooBig(String message) {
            super(message);
        }
    }

    /** La version du format que ce code écrit, et la plus récente qu'il lit. */
    public static final int FORMAT = 1;
    /** Les quatre premiers octets d'un fichier. */
    private static final byte[] MAGIC = {'E', 'S', 'B', 'P'};
    private static final int HEADER = 4 + 4 + 4 * 3 + 4 + 4;
    /** Ce que le corps décompressé peut peser en plus de trois octets par place, par défaut. */
    private static final long DEFAULT_EXTRA = 64L << 20;

    private BlueprintCodec() {
    }

    // Écriture

    /**
     * {@return le fichier de ce plan}
     *
     * @param blueprint le plan
     */
    public static byte[] write(Blueprint blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        byte[] body = body(blueprint);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(HEADER + body.length + 4);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.write(MAGIC);
            out.writeInt(FORMAT);
            out.writeInt(blueprint.sizeX());
            out.writeInt(blueprint.sizeY());
            out.writeInt(blueprint.sizeZ());
            out.writeInt(blueprint.dataVersion());
            out.writeInt(body.length);
            out.write(body);
            CRC32 crc = new CRC32();
            crc.update(bytes.toByteArray());
            out.writeInt((int) crc.getValue());
        } catch (IOException e) {
            throw new IllegalStateException("a plan cannot be written to memory", e);
        }
        return bytes.toByteArray();
    }

    private static byte[] body(Blueprint blueprint) {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(packed, 1 << 16))) {
            List<String> palette = blueprint.palette();
            varint(out, palette.size());
            for (String state : palette) {
                text(out, state);
            }
            short[] blocks = blueprint.blocks();
            // En deux passages, sans liste des suites : un grand plan très mélangé n'en tiendrait pas une.
            int runs = 0;
            for (int i = 1; i <= blocks.length; i++) {
                if (i == blocks.length || blocks[i] != blocks[i - 1]) {
                    runs++;
                }
            }
            varint(out, runs);
            int start = 0;
            for (int i = 1; i <= blocks.length; i++) {
                if (i == blocks.length || blocks[i] != blocks[start]) {
                    varint(out, i - start);
                    varint(out, blocks[start] & 0xFFFF);
                    start = i;
                }
            }
            varint(out, blueprint.blockData().size());
            int last = 0;
            for (BlockData data : blueprint.blockData()) {
                varint(out, data.index() - last);
                last = data.index();
                bytes(out, data.nbt());
            }
            varint(out, blueprint.entities().size());
            for (EntityData entity : blueprint.entities()) {
                out.writeDouble(entity.x());
                out.writeDouble(entity.y());
                out.writeDouble(entity.z());
                bytes(out, entity.nbt());
            }
            Map<String, int[]> anchors = new TreeMap<>(blueprint.anchors());
            varint(out, anchors.size());
            for (Map.Entry<String, int[]> anchor : anchors.entrySet()) {
                text(out, anchor.getKey());
                for (int coordinate : anchor.getValue()) {
                    varint(out, coordinate);
                }
            }
            Map<String, String> meta = new TreeMap<>(blueprint.meta());
            varint(out, meta.size());
            for (Map.Entry<String, String> entry : meta.entrySet()) {
                text(out, entry.getKey());
                text(out, entry.getValue());
            }
        } catch (IOException e) {
            throw new IllegalStateException("a plan cannot be written to memory", e);
        }
        return packed.toByteArray();
    }

    private static void varint(DataOutputStream out, int value) throws IOException {
        int rest = value;
        while ((rest & ~0x7F) != 0) {
            out.writeByte((rest & 0x7F) | 0x80);
            rest >>>= 7;
        }
        out.writeByte(rest);
    }

    private static void text(DataOutputStream out, String text) throws IOException {
        bytes(out, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void bytes(DataOutputStream out, byte[] bytes) throws IOException {
        varint(out, bytes.length);
        out.write(bytes);
    }

    // Lecture

    /**
     * Lit le fichier d'un plan, avec la marge ordinaire pour ce que le corps décompressé a de plus que les places (64 Mio).
     *
     * @param bytes     le fichier
     * @param maxVolume le plus de places qu'on accepte (jamais plus de {@link Blueprint#MAX_VOLUME})
     * @return le plan
     * @throws TooBig                   si le fichier annonce plus de places que {@code maxVolume} (vu dès l'en-tête, avant
     *                                  toute allocation)
     * @throws IllegalArgumentException si le fichier n'est pas un plan, est abîmé ou vient d'une version plus récente
     */
    public static Blueprint read(byte[] bytes, long maxVolume) {
        return read(bytes, maxVolume, DEFAULT_EXTRA);
    }

    /**
     * Lit le fichier d'un plan.
     *
     * @param bytes      le fichier
     * @param maxVolume  le plus de places qu'on accepte (jamais plus de {@link Blueprint#MAX_VOLUME})
     * @param extraBytes ce que le corps décompressé peut peser en plus de trois octets par place (palette, données des
     *                   blocs, entités…) ; au-delà il est refusé sans être déplié
     * @return le plan
     * @throws TooBig                   si le fichier annonce plus de places que {@code maxVolume} (vu dès l'en-tête, avant
     *                                  toute allocation)
     * @throws IllegalArgumentException si le fichier n'est pas un plan, est abîmé ou vient d'une version plus récente
     */
    public static Blueprint read(byte[] bytes, long maxVolume, long extraBytes) {
        Objects.requireNonNull(bytes, "bytes");
        try {
            return parse(bytes, Math.min(maxVolume, Blueprint.MAX_VOLUME), Math.max(extraBytes, 0));
        } catch (EOFException e) {
            throw new IllegalArgumentException("the plan is cut short: " + e.getMessage(), e);
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException refused) {
                throw refused;
            }
            throw new IllegalArgumentException("the plan is damaged: " + e, e);
        }
    }

    private static Blueprint parse(byte[] bytes, long maxVolume, long extra) throws IOException {
        if (bytes.length < HEADER + 4) {
            throw new IllegalArgumentException("not a plan: " + bytes.length + " bytes is too short for its header");
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        for (byte expected : MAGIC) {
            if (in.readByte() != expected) {
                throw new IllegalArgumentException("not a plan: it does not start with ESBP");
            }
        }
        int format = in.readInt();
        if (format > FORMAT) {
            throw new IllegalArgumentException("this plan was written by a newer format (version " + format
                    + "), this one reads up to version " + FORMAT);
        }
        if (format < 1) {
            throw new IllegalArgumentException("unknown plan format version " + format);
        }
        int sizeX = in.readInt();
        int sizeY = in.readInt();
        int sizeZ = in.readInt();
        int dataVersion = in.readInt();
        int bodyLength = in.readInt();
        // Avant toute allocation : la taille annoncée est bornée, sans multiplication qui déborde.
        long volume = announced(sizeX, sizeY, sizeZ, maxVolume);
        if (dataVersion < 0) {
            throw new IllegalArgumentException("the plan has a negative data version " + dataVersion);
        }
        if (bodyLength < 0 || bodyLength != bytes.length - HEADER - 4) {
            throw new IllegalArgumentException("the plan announces a body of " + bodyLength + " bytes, the file holds "
                    + (bytes.length - HEADER - 4) + ": it is cut short or has more after it");
        }
        CRC32 crc = new CRC32();
        crc.update(bytes, 0, bytes.length - 4);
        int expected = (int) crc.getValue();
        int found = new DataInputStream(new ByteArrayInputStream(bytes, bytes.length - 4, 4)).readInt();
        if (found != expected) {
            throw new IllegalArgumentException("the checksum of the plan is wrong: the file is damaged");
        }
        long allowance = 3 * volume + extra;
        Bounded body = new Bounded(new GZIPInputStream(new ByteArrayInputStream(bytes, HEADER, bodyLength), 1 << 14),
                allowance);
        DataInputStream data = new DataInputStream(body);

        int paletteSize = count(data, Blueprint.MAX_PALETTE, "palette");
        List<String> palette = new ArrayList<>(Math.min(paletteSize, 1024));
        for (int i = 0; i < paletteSize; i++) {
            palette.add(text(data, body, "a state"));
        }
        int runCount = count(data, (int) volume, "runs");
        short[] blocks = new short[(int) volume];
        long placed = 0;
        for (int i = 0; i < runCount; i++) {
            int length = varint(data);
            int state = varint(data);
            if (length < 1 || length > volume - placed) {
                throw new IllegalArgumentException("a run of " + length + " places, " + (volume - placed) + " left");
            }
            if (state >= paletteSize) {
                throw new IllegalArgumentException("a run of state " + state + ", the palette has " + paletteSize);
            }
            Arrays.fill(blocks, (int) placed, (int) placed + length, (short) state);
            placed += length;
        }
        if (placed != volume) {
            throw new IllegalArgumentException("the runs cover " + placed + " places of " + volume);
        }
        int dataCount = count(data, (int) volume, "block data");
        List<BlockData> blockData = new ArrayList<>(Math.min(dataCount, 1024));
        long index = 0;
        for (int i = 0; i < dataCount; i++) {
            index += varint(data);
            if (index >= volume || (i > 0 && index == blockData.get(i - 1).index())) {
                throw new IllegalArgumentException("block data at place " + index + ", the plan has " + volume
                        + " or the places do not increase");
            }
            blockData.add(new BlockData((int) index, nbt(data, body)));
        }
        int entityCount = count(data, Integer.MAX_VALUE, "entities");
        List<EntityData> entities = new ArrayList<>(Math.min(entityCount, 1024));
        for (int i = 0; i < entityCount; i++) {
            double x = data.readDouble();
            double y = data.readDouble();
            double z = data.readDouble();
            entities.add(new EntityData(x, y, z, nbt(data, body)));
        }
        int anchorCount = count(data, Integer.MAX_VALUE, "anchors");
        Map<String, int[]> anchors = new LinkedHashMap<>();
        for (int i = 0; i < anchorCount; i++) {
            String name = text(data, body, "an anchor name");
            if (anchors.put(name, new int[] {varint(data), varint(data), varint(data)}) != null) {
                throw new IllegalArgumentException("the anchor " + name + " is twice in the plan");
            }
        }
        int metaCount = count(data, Integer.MAX_VALUE, "meta entries");
        Map<String, String> meta = new LinkedHashMap<>();
        for (int i = 0; i < metaCount; i++) {
            String key = text(data, body, "a meta key");
            if (meta.put(key, text(data, body, "a meta value")) != null) {
                throw new IllegalArgumentException("the meta key " + key + " is twice in the plan");
            }
        }
        if (data.read() != -1) {
            throw new IllegalArgumentException("the plan has more after its last part");
        }
        return new Blueprint(sizeX, sizeY, sizeZ, palette, blocks, blockData, entities, anchors, dataVersion, meta);
    }

    /** Vérifie la taille annoncée sans rien allouer. */
    private static long announced(int sizeX, int sizeY, int sizeZ, long maxVolume) {
        if (sizeX < 1 || sizeY < 1 || sizeZ < 1) {
            throw new IllegalArgumentException("the plan announces a size of " + sizeX + " x " + sizeY + " x " + sizeZ
                    + ", at least 1 each way");
        }
        long plane = (long) sizeX * sizeY;
        if (plane > maxVolume || plane * sizeZ > maxVolume) {
            throw new TooBig("the plan announces " + sizeX + " x " + sizeY + " x " + sizeZ
                    + " blocks, at most " + maxVolume + " places are accepted");
        }
        return plane * sizeZ;
    }

    /** Un entier à longueur variable de 0 à 2³¹−1 : cinq octets au plus, jamais de dépassement. */
    private static int varint(DataInputStream in) throws IOException {
        long value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int next = in.readUnsignedByte();
            value |= (long) (next & 0x7F) << shift;
            if ((next & 0x80) == 0) {
                if (value > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException("a number over 2^31 - 1 in the plan");
                }
                return (int) value;
            }
        }
        throw new IllegalArgumentException("a number of more than five bytes in the plan");
    }

    private static int count(DataInputStream in, int max, String what) throws IOException {
        int count = varint(in);
        if (count > max) {
            throw new IllegalArgumentException("the plan announces " + count + " " + what + ", at most " + max);
        }
        return count;
    }

    private static String text(DataInputStream in, Bounded body, String what) throws IOException {
        int length = varint(in);
        if (length > body.remaining()) {
            throw new IllegalArgumentException(what + " of " + length + " bytes, at most " + body.remaining()
                    + " are left in the plan");
        }
        // Lu par morceaux, comme les données : la longueur annoncée ne réserve rien.
        byte[] raw = in.readNBytes(length);
        if (raw.length != length) {
            throw new EOFException(what + " of " + length + " bytes, " + raw.length + " found");
        }
        return new String(raw, StandardCharsets.UTF_8);
    }

    private static byte[] nbt(DataInputStream in, Bounded body) throws IOException {
        int length = varint(in);
        if (length < 0 || length > body.remaining()) {
            throw new IllegalArgumentException("data of " + length + " bytes, " + body.remaining()
                    + " are left in the plan");
        }
        // Lu par morceaux : la longueur annoncée ne réserve rien avant que les octets soient là.
        byte[] raw = in.readNBytes(length);
        if (raw.length != length) {
            throw new EOFException("data of " + length + " bytes, " + raw.length + " found");
        }
        return raw;
    }

    /** Un flux qui refuse de rendre plus d'octets que la marge : la décompression s'arrête là, pas à la fin d'une bombe. */
    private static final class Bounded extends FilterInputStream {
        private final long limit;
        private long read;

        private Bounded(InputStream in, long limit) {
            super(in);
            this.limit = limit;
        }

        long remaining() {
            return limit - read;
        }

        private void count(long n) {
            read += n;
            if (read > limit) {
                throw new IllegalArgumentException("the body of the plan is larger than the " + limit
                        + " bytes it may take once unpacked");
            }
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                count(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            // Jamais plus que la marge : une lecture en bloc ne déplie pas au-delà.
            int allowed = (int) Math.min(length, Math.max(limit - read + 1, 1));
            int n = super.read(buffer, offset, allowed);
            if (n > 0) {
                count(n);
            }
            return n;
        }
    }
}
