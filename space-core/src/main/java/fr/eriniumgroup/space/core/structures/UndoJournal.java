package fr.eriniumgroup.space.core.structures;

import fr.eriniumgroup.space.core.coordinates.Box;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Le journal d'annulation d'un travail de pose ou de déplacement : un fichier où l'on <b>ajoute</b>, avant chaque
 * modification du monde, ce que cette modification va écraser. Défaire un travail, après un échec ou un arrêt brutal,
 * c'est remettre ces états en place, du plus récent au plus ancien.
 *
 * <p>Le fichier : l'étiquette {@code ESUJ}, un entier de format, puis des enregistrements. Chacun est
 * {@code longueur | type | corps | CRC32 du type et du corps}. Le premier est l'en-tête. Un enregistrement dont la fin n'a
 * pas pu être écrite (coupure) est <b>ignoré</b> : il est le dernier, et rien du monde n'a été modifié à son sujet, puisqu'on
 * ne modifie qu'après avoir forcé l'écriture jusqu'au disque. Un enregistrement abîmé qui n'est pas le dernier ne peut pas
 * être sauté (ce qu'il disait est perdu) : la lecture s'arrête là et le dit ({@link Contents#damaged()}).
 *
 * <p>Défaire est <b>idempotent</b> : on remet un état d'origine, qu'il ait été modifié ou non. Rejouer le retour arrière
 * après un second arrêt donne le même résultat. Java pur : ce paquet ne connaît ni Minecraft ni Forge, les états et les
 * données sont du texte et des octets.
 */
public final class UndoJournal {
    /** Ce que le travail fait. */
    public enum Kind {
        /** Une pose. */
        PLACE,
        /** Un déplacement : poser à la cible, puis effacer la source. */
        MOVE
    }

    /**
     * Une zone que le travail verrouille et modifie.
     *
     * @param dimension l'identifiant du monde
     * @param box       la zone, bornes comprises
     */
    public record Zone(String dimension, Box box) {
        /**
         * Vérifie les valeurs.
         *
         * @param dimension l'identifiant du monde
         * @param box       la zone
         */
        public Zone {
            Objects.requireNonNull(dimension, "dimension");
            Objects.requireNonNull(box, "box");
        }
    }

    /**
     * Le début du fichier : qui, quoi, où.
     *
     * @param job       l'identifiant du travail
     * @param kind      son genre
     * @param startedAt l'heure du système où il a commencé, en secondes depuis 1970
     * @param zones     ses zones, la cible d'abord, puis la source d'un déplacement (au plus {@value #MAX_ZONES})
     */
    public record Header(UUID job, Kind kind, double startedAt, List<Zone> zones) {
        /** Le plus de zones d'un travail. */
        public static final int MAX_ZONES = 8;

        /**
         * Vérifie les valeurs et copie la liste.
         *
         * @param job       le travail
         * @param kind      son genre
         * @param startedAt l'heure de départ
         * @param zones     ses zones
         */
        public Header {
            Objects.requireNonNull(job, "job");
            Objects.requireNonNull(kind, "kind");
            if (zones.size() > MAX_ZONES) {
                throw new IllegalArgumentException("more than " + MAX_ZONES + " zones");
            }
            zones = List.copyOf(zones);
        }
    }

    /** Ce qui s'écrit après l'en-tête. */
    public sealed interface Entry permits Batch, PhaseDone, Committed {
    }

    /**
     * Un bloc tel qu'il était avant d'être modifié.
     *
     * @param x     x du bloc dans le monde
     * @param y     y
     * @param z     z
     * @param state l'état, écrit comme dans le jeu ({@code minecraft:oak_door[facing=north]})
     * @param data  les données du bloc (octets NBT), ou {@code null} s'il n'en avait pas
     */
    public record Cell(int x, int y, int z, String state, byte[] data) {
        /**
         * Vérifie l'état.
         *
         * @param x     x
         * @param y     y
         * @param z     z
         * @param state l'état
         * @param data  les données, ou {@code null}
         */
        public Cell {
            Objects.requireNonNull(state, "state");
        }
    }

    /**
     * Ce qu'une tranche du travail va changer, tel que c'était. Écrite et forcée <b>avant</b> la modification.
     *
     * @param zone    la zone de l'en-tête où elle se passe
     * @param cells   les blocs, dans l'ordre où le travail les modifie
     * @param created les entités que la tranche crée : défaire les retire par leur identifiant
     * @param removed les entités que la tranche retire, chacune avec toutes ses données : défaire les recrée si elles manquent
     */
    public record Batch(int zone, List<Cell> cells, List<UUID> created, List<byte[]> removed) implements Entry {
        /**
         * Copie les listes.
         *
         * @param zone    la zone
         * @param cells   les blocs
         * @param created les entités créées
         * @param removed les entités retirées
         */
        public Batch {
            cells = List.copyOf(cells);
            created = List.copyOf(created);
            removed = List.copyOf(removed);
        }
    }

    /**
     * La zone est finie : un déplacement a posé à sa cible, il va maintenant effacer sa source.
     *
     * @param zone la zone finie
     */
    public record PhaseDone(int zone) implements Entry {
    }

    /** Tout le travail est fait : plus rien à défaire. */
    public record Committed() implements Entry {
    }

    /** Ce qu'il faut faire d'un journal. */
    public enum Outcome {
        /** Pas d'en-tête lisible : rien n'a jamais été modifié, le fichier ne sert à rien. */
        EMPTY,
        /** Le travail est fini : le fichier ne sert plus. */
        COMMITTED,
        /** Le travail n'est pas fini : il faut le défaire. */
        UNDO
    }

    /**
     * Ce qu'un fichier dit.
     *
     * @param header  l'en-tête, {@code null} s'il manque ou est coupé
     * @param entries les enregistrements lus, dans l'ordre
     * @param torn    vrai si la fin du fichier est coupée (un enregistrement incomplet ou à somme fausse, le dernier)
     * @param damaged vrai si un enregistrement qui n'est pas le dernier est abîmé : ce qui le suit n'est pas lu
     */
    public record Contents(Header header, List<Entry> entries, boolean torn, boolean damaged) {
        /**
         * Copie la liste.
         *
         * @param header  l'en-tête
         * @param entries les enregistrements
         * @param torn    la fin est coupée
         * @param damaged un enregistrement est abîmé
         */
        public Contents {
            entries = List.copyOf(entries);
        }

        /** {@return vrai si la marque « fini » est là} */
        public boolean committed() {
            return entries.stream().anyMatch(entry -> entry instanceof Committed);
        }

        /** {@return ce qu'il faut en faire} */
        public Outcome outcome() {
            if (header == null) {
                return Outcome.EMPTY;
            }
            return committed() ? Outcome.COMMITTED : Outcome.UNDO;
        }

        /** {@return les tranches à défaire, la plus récente d'abord ; vide si le travail est fini ou sans en-tête} */
        public List<Batch> undoOrder() {
            if (outcome() != Outcome.UNDO) {
                return List.of();
            }
            List<Batch> batches = new ArrayList<>();
            for (Entry entry : entries) {
                if (entry instanceof Batch batch) {
                    batches.add(batch);
                }
            }
            Collections.reverse(batches);
            return Collections.unmodifiableList(batches);
        }
    }

    private static final byte[] MAGIC = {'E', 'S', 'U', 'J'};
    private static final int VERSION = 1;
    private static final int PREFIX = 8;
    private static final byte HEADER = 1;
    private static final byte BATCH = 2;
    private static final byte PHASE = 3;
    private static final byte COMMITTED = 4;
    /** Le plus qu'un enregistrement déplie : au-delà, le fichier n'est pas de nous. */
    private static final int MAX_RAW = 256 << 20;
    /** Le meilleur rapport de dépliage de Deflate est d'environ 1 032 pour 1 : plus, c'est une bombe. */
    private static final int MAX_RATIO = 1100;
    private static final int ATTEMPTS = 20;

    private UndoJournal() {
    }

    // Écrire

    /**
     * {@return le début d'un fichier : l'étiquette, le format et l'en-tête} À écrire en tête du premier ajout.
     *
     * @param header l'en-tête
     */
    public static byte[] prefix(Header header) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(MAGIC);
        out.writeBytes(new byte[] {0, 0, 0, VERSION});
        out.writeBytes(framed(HEADER, headerBody(header)));
        return out.toByteArray();
    }

    /**
     * {@return un enregistrement, prêt à être ajouté au fichier}
     *
     * @param entry l'enregistrement
     */
    public static byte[] frame(Entry entry) {
        Objects.requireNonNull(entry, "entry");
        if (entry instanceof Batch batch) {
            return framed(BATCH, batchBody(batch));
        }
        if (entry instanceof PhaseDone done) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            writeInt(body, done.zone());
            return framed(PHASE, body.toByteArray());
        }
        return framed(COMMITTED, new byte[0]);
    }

    private static byte[] framed(byte type, byte[] body) {
        byte[] payload = new byte[body.length + 1];
        payload[0] = type;
        System.arraycopy(body, 0, payload, 1, body.length);
        CRC32 crc = new CRC32();
        crc.update(payload);
        ByteArrayOutputStream out = new ByteArrayOutputStream(payload.length + 8);
        writeInt(out, payload.length);
        out.writeBytes(payload);
        writeInt(out, (int) crc.getValue());
        return out.toByteArray();
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write(value >>> 24);
        out.write(value >>> 16);
        out.write(value >>> 8);
        out.write(value);
    }

    private static byte[] headerBody(Header header) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeLong(header.job().getMostSignificantBits());
            out.writeLong(header.job().getLeastSignificantBits());
            out.writeByte(header.kind().ordinal());
            out.writeDouble(header.startedAt());
            out.writeByte(header.zones().size());
            for (Zone zone : header.zones()) {
                out.writeUTF(zone.dimension());
                Box box = zone.box();
                out.writeInt(box.minX());
                out.writeInt(box.minY());
                out.writeInt(box.minZ());
                out.writeInt(box.maxX());
                out.writeInt(box.maxY());
                out.writeInt(box.maxZ());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static byte[] batchBody(Batch batch) {
        Map<String, Integer> palette = new LinkedHashMap<>();
        for (Cell cell : batch.cells()) {
            palette.putIfAbsent(cell.state(), palette.size());
        }
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(raw)) {
            out.writeInt(batch.zone());
            varint(out, batch.cells().size());
            varint(out, palette.size());
            for (String state : palette.keySet()) {
                out.writeUTF(state);
            }
            int x = 0;
            int y = 0;
            int z = 0;
            for (Cell cell : batch.cells()) {
                varint(out, zigzag(cell.x() - x));
                varint(out, zigzag(cell.y() - y));
                varint(out, zigzag(cell.z() - z));
                x = cell.x();
                y = cell.y();
                z = cell.z();
                varint(out, palette.get(cell.state()));
                if (cell.data() == null) {
                    varint(out, 0);
                } else {
                    varint(out, cell.data().length + 1L);
                    out.write(cell.data());
                }
            }
            varint(out, batch.created().size());
            for (UUID id : batch.created()) {
                out.writeLong(id.getMostSignificantBits());
                out.writeLong(id.getLeastSignificantBits());
            }
            varint(out, batch.removed().size());
            for (byte[] entity : batch.removed()) {
                varint(out, entity.length);
                out.write(entity);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] bytes = raw.toByteArray();
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            deflater.setInput(bytes);
            deflater.finish();
            ByteArrayOutputStream packed = new ByteArrayOutputStream(bytes.length / 4 + 16);
            writeInt(packed, bytes.length);
            byte[] buffer = new byte[8192];
            while (!deflater.finished()) {
                packed.write(buffer, 0, deflater.deflate(buffer));
            }
            return packed.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static int zigzag(int value) {
        return (value << 1) ^ (value >> 31);
    }

    private static int unzigzag(int value) {
        return (value >>> 1) ^ -(value & 1);
    }

    private static void varint(DataOutputStream out, long value) throws IOException {
        while ((value & ~0x7FL) != 0) {
            out.writeByte((int) ((value & 0x7F) | 0x80));
            value >>>= 7;
        }
        out.writeByte((int) value);
    }

    /**
     * Ajoute ces octets au fichier (il est créé, avec ses dossiers, s'il n'existe pas) et les <b>force</b> jusqu'au disque :
     * au retour, une coupure de courant ne les perd plus. Appelable depuis n'importe quel fil.
     *
     * @param file  le fichier
     * @param bytes ce qu'on ajoute : {@link #prefix} puis des {@link #frame}
     * @throws IOException si l'écriture échoue
     */
    public static void append(Path file, byte[] bytes) throws IOException {
        append(file, bytes, UndoJournal::writeAll);
    }

    /** Le geste d'écriture sur le canal, séparé pour que les essais puissent le faire échouer à mi-chemin. */
    interface Writer {
        void write(FileChannel channel, ByteBuffer bytes) throws IOException;
    }

    private static void writeAll(FileChannel channel, ByteBuffer bytes) throws IOException {
        while (bytes.hasRemaining()) {
            channel.write(bytes);
        }
    }

    static void append(Path file, byte[] bytes, Writer writer) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        // La taille du fichier avant cet ajout : une tentative qui échoue à mi-chemin peut avoir laissé une moitié
        // d'enregistrement, que la suivante ne doit pas suivre (le CRC la dirait abîmée, et tout le journal derrière avec).
        long size = -1;
        for (int attempt = 0; ; attempt++) {
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                    StandardOpenOption.APPEND)) {
                if (size < 0) {
                    size = channel.size();
                } else if (channel.size() != size) {
                    channel.truncate(size);
                }
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                writer.write(channel, buffer);
                channel.force(true);
                return;
            } catch (FileSystemException e) {
                // Sous Windows un antivirus peut tenir un fichier un instant.
                if (attempt >= ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(25);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    // Lire

    /**
     * Lit un fichier.
     *
     * @param file le fichier
     * @return ce qu'il dit
     * @throws IOException              si la lecture échoue
     * @throws IllegalArgumentException si ce n'est pas un journal, ou s'il vient d'un format plus récent
     */
    public static Contents read(Path file) throws IOException {
        return read(Files.readAllBytes(file));
    }

    /**
     * Lit des octets de journal. Ne lève rien pour un fichier coupé ou abîmé : {@link Contents#torn()} et
     * {@link Contents#damaged()} le disent, et ce qui était lisible est rendu.
     *
     * @param bytes le fichier
     * @return ce qu'il dit
     * @throws IllegalArgumentException si ce n'est pas un journal, ou s'il vient d'un format plus récent
     */
    public static Contents read(byte[] bytes) {
        int size = bytes.length;
        if (size < PREFIX) {
            for (int i = 0; i < Math.min(size, MAGIC.length); i++) {
                if (bytes[i] != MAGIC[i]) {
                    throw new IllegalArgumentException("not an undo journal");
                }
            }
            return new Contents(null, List.of(), size > 0, false);
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (bytes[i] != MAGIC[i]) {
                throw new IllegalArgumentException("not an undo journal");
            }
        }
        int version = ByteBuffer.wrap(bytes, 4, 4).getInt();
        if (version > VERSION) {
            throw new IllegalArgumentException("this journal is of a newer format (" + version + ", this engine reads up to "
                    + VERSION + ")");
        }
        if (version < 1) {
            throw new IllegalArgumentException("not an undo journal: format " + version);
        }
        Header header = null;
        List<Entry> entries = new ArrayList<>();
        boolean torn = false;
        boolean damaged = false;
        int at = PREFIX;
        while (at < size) {
            if (size - at < 4) {
                torn = true;
                break;
            }
            int length = ByteBuffer.wrap(bytes, at, 4).getInt();
            if (length < 1) {
                // Une fin remplie de zéros (un système de fichiers qui a étendu le fichier avant de l'écrire) est une coupure.
                if (zeros(bytes, at)) {
                    torn = true;
                } else {
                    damaged = true;
                }
                break;
            }
            long end = (long) at + 4 + length + 4;
            if (end > size) {
                torn = true;
                break;
            }
            CRC32 crc = new CRC32();
            crc.update(bytes, at + 4, length);
            int sum = ByteBuffer.wrap(bytes, at + 4 + length, 4).getInt();
            if (sum != (int) crc.getValue()) {
                if (end == size) {
                    torn = true;
                } else {
                    damaged = true;
                }
                break;
            }
            try {
                byte type = bytes[at + 4];
                ByteBuffer body = ByteBuffer.wrap(bytes, at + 5, length - 1);
                if (header == null) {
                    if (type != HEADER) {
                        damaged = true;
                        break;
                    }
                    header = decodeHeader(body);
                } else {
                    Entry entry = decodeEntry(type, body);
                    entries.add(entry);
                }
            } catch (IOException | RuntimeException e) {
                damaged = true;
                break;
            }
            at = (int) end;
        }
        return new Contents(header, entries, torn, damaged);
    }

    private static boolean zeros(byte[] bytes, int from) {
        for (int i = from; i < bytes.length; i++) {
            if (bytes[i] != 0) {
                return false;
            }
        }
        return true;
    }

    private static Header decodeHeader(ByteBuffer body) throws IOException {
        DataInputStream in = stream(body);
        UUID job = new UUID(in.readLong(), in.readLong());
        int kind = in.readUnsignedByte();
        if (kind >= Kind.values().length) {
            throw new IOException("unknown kind " + kind);
        }
        double startedAt = in.readDouble();
        int zones = in.readUnsignedByte();
        if (zones > Header.MAX_ZONES) {
            throw new IOException("too many zones");
        }
        List<Zone> list = new ArrayList<>(zones);
        for (int i = 0; i < zones; i++) {
            String dimension = in.readUTF();
            list.add(new Zone(dimension, new Box(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt(),
                    in.readInt())));
        }
        return new Header(job, Kind.values()[kind], startedAt, list);
    }

    private static Entry decodeEntry(byte type, ByteBuffer body) throws IOException {
        switch (type) {
            case BATCH:
                return decodeBatch(body);
            case PHASE:
                return new PhaseDone(stream(body).readInt());
            case COMMITTED:
                return new Committed();
            default:
                throw new IOException("unknown record " + type);
        }
    }

    private static DataInputStream stream(ByteBuffer body) {
        return new DataInputStream(new ByteArrayInputStream(body.array(), body.arrayOffset() + body.position(),
                body.remaining()));
    }

    private static Batch decodeBatch(ByteBuffer body) throws IOException {
        int rawLength = body.getInt();
        int packedLength = body.remaining();
        if (rawLength < 0 || rawLength > MAX_RAW || (long) rawLength > (long) packedLength * MAX_RATIO + 1024) {
            throw new IOException("a record of " + rawLength + " bytes unpacked from " + packedLength);
        }
        byte[] raw = new byte[rawLength];
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(body.array(), body.arrayOffset() + body.position(), packedLength);
            int done = 0;
            while (done < rawLength) {
                int count = inflater.inflate(raw, done, rawLength - done);
                if (count == 0 && (inflater.finished() || inflater.needsInput() || inflater.needsDictionary())) {
                    break;
                }
                done += count;
            }
            if (done != rawLength || !inflater.finished() && inflater.inflate(new byte[1]) != 0) {
                throw new IOException("a record that does not unpack to its length");
            }
        } catch (DataFormatException e) {
            throw new IOException("a record that does not unpack: " + e.getMessage(), e);
        } finally {
            inflater.end();
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
        int zone = in.readInt();
        int count = (int) boundedCount(in, raw, 5);
        int paletteSize = (int) boundedCount(in, raw, 2);
        List<String> palette = new ArrayList<>(paletteSize);
        for (int i = 0; i < paletteSize; i++) {
            palette.add(in.readUTF());
        }
        List<Cell> cells = new ArrayList<>(count);
        int x = 0;
        int y = 0;
        int z = 0;
        for (int i = 0; i < count; i++) {
            x += unzigzag((int) readVarint(in));
            y += unzigzag((int) readVarint(in));
            z += unzigzag((int) readVarint(in));
            long state = readVarint(in);
            if (state < 0 || state >= palette.size()) {
                throw new IOException("a cell with the state " + state + " of " + palette.size());
            }
            long dataLength = readVarint(in) - 1;
            byte[] data = null;
            if (dataLength >= 0) {
                if (dataLength > in.available()) {
                    throw new EOFException("data longer than the record");
                }
                data = new byte[(int) dataLength];
                in.readFully(data);
            }
            cells.add(new Cell(x, y, z, palette.get((int) state), data));
        }
        int created = (int) boundedCount(in, raw, 16);
        List<UUID> ids = new ArrayList<>(created);
        for (int i = 0; i < created; i++) {
            ids.add(new UUID(in.readLong(), in.readLong()));
        }
        int removed = (int) boundedCount(in, raw, 1);
        List<byte[]> entities = new ArrayList<>(removed);
        for (int i = 0; i < removed; i++) {
            long length = readVarint(in);
            if (length < 0 || length > in.available()) {
                throw new EOFException("an entity longer than the record");
            }
            byte[] entity = new byte[(int) length];
            in.readFully(entity);
            entities.add(entity);
        }
        if (in.available() != 0) {
            throw new IOException("bytes left at the end of a record");
        }
        return new Batch(zone, cells, ids, entities);
    }

    /** Un nombre d'éléments annoncé : au moins {@code each} octets chacun, donc jamais plus que ce qui reste. */
    private static long boundedCount(DataInputStream in, byte[] raw, int each) throws IOException {
        long count = readVarint(in);
        if (count < 0 || count * each > in.available() + each) {
            throw new IOException("a count of " + count + " with " + in.available() + " bytes left");
        }
        return count;
    }

    private static long readVarint(DataInputStream in) throws IOException {
        long value = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int next = in.readUnsignedByte();
            value |= (long) (next & 0x7F) << shift;
            if ((next & 0x80) == 0) {
                return value;
            }
        }
        throw new IOException("a number that does not end");
    }
}
