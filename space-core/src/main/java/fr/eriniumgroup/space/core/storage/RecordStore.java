package fr.eriniumgroup.space.core.storage;

import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.persistence.Backups;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Consumer;
import java.util.zip.CRC32;

/**
 * Enregistrements clé → octets, groupés en fichiers. Chaque fichier est remplacé d'un bloc ; une transaction qui en
 * touche plusieurs est d'abord écrite dans un journal, rejoué à l'ouverture si elle a été interrompue. Une table
 * ou un fichier vide n'existe pas sur le disque.
 */
public final class RecordStore implements Records {
    private static final String SUFFIX = ".esr";
    private static final String JOURNAL = "journal.esj";
    /** Suit le nom d'un fichier mis de côté ; aucun autre nom ne peut le contenir (voir {@link Names}). */
    private static final String ASIDE = ".corrupt-";
    private static final int JOURNAL_MAGIC = 0x45534A4C;

    private final Path root;
    private final CommitHook hook;
    private final List<Notice> problems = new ArrayList<>();
    /** Chaque fichier mis de côté, et ce qu'il y a à en dire. */
    private final Map<Path, Notice> setAside = new ConcurrentSkipListMap<>();
    /** La copie de chaque fichier abîmé qui n'a pas encore pu être réécrit. */
    private final Map<Path, Path> copies = new HashMap<>();
    /** À qui dire un problème, et combien ont déjà été dits. */
    private Consumer<Notice> onProblem;
    private int told;

    private record ShardName(String table, String shard) {
    }

    private RecordStore(Path root, CommitHook hook) {
        this.root = root;
        this.hook = hook;
    }

    public static RecordStore open(Path root) throws IOException {
        return open(root, CommitHook.NONE);
    }

    public static RecordStore open(Path root, CommitHook hook) throws IOException {
        return open(root, hook, null);
    }

    /** @param onProblem voir {@link #onProblem}, ou nul ; il entend aussi ce qu'une ouverture a trouvé avant d'échouer */
    public static RecordStore open(Path root, CommitHook hook, Consumer<Notice> onProblem) throws IOException {
        RecordStore store = new RecordStore(root, hook);
        store.onProblem = onProblem;
        store.sweep();
        store.recover();
        return store;
    }

    public synchronized Optional<byte[]> get(Key key) {
        return Optional.ofNullable(readShard(key.table(), key.shard()).get(key.id()));
    }

    public synchronized Map<String, byte[]> readShard(String table, String shard) {
        try {
            recover();
            return load(file(table, shard));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized List<String> tables() {
        return list(root, "t_", "");
    }

    public synchronized List<String> shards(String table) {
        return list(tableDirectory(table), "s_", SUFFIX);
    }

    public synchronized void commit(Transaction transaction) {
        if (transaction.isEmpty()) {
            return;
        }
        try {
            recover();
            Map<ShardName, List<Transaction.Op>> byShard = group(transaction.ops);
            boolean journaled = byShard.size() > 1;
            if (journaled) {
                DurableFiles.replace(root.resolve(JOURNAL), encodeJournal(transaction.ops));
                hook.at("journal");
            }
            int index = 0;
            for (Map.Entry<ShardName, List<Transaction.Op>> entry : byShard.entrySet()) {
                hook.at("shard:" + index++);
                apply(entry.getKey(), entry.getValue());
            }
            if (journaled) {
                hook.at("cleanup");
                DurableFiles.delete(root.resolve(JOURNAL));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Les fichiers trouvés abîmés depuis l'ouverture, et ce qui en a été fait. */
    public synchronized List<Notice> problems() {
        return List.copyOf(problems);
    }

    /**
     * À qui dire chaque problème : une seule fois, dès qu'il est trouvé, du fil qui lisait ou écrivait. Ceux que personne n'a
     * encore entendus sont dits aussitôt.
     */
    public synchronized void onProblem(Consumer<Notice> listener) {
        onProblem = listener;
        tell();
    }

    private void tell() {
        while (onProblem != null && told < problems.size()) {
            onProblem.accept(problems.get(told++));
        }
    }

    private void report(Path aside, Notice problem) {
        setAside.put(aside, problem);
        problems.add(problem);
        tell();
    }

    /**
     * {@return combien de fichiers abîmés, mis de côté par cette ouverture ou par une autre, sont encore là} Ce qu'ils
     * ont perdu ne se sait qu'en les regardant : ils comptent tant que personne ne les a retirés. N'attend pas une
     * écriture en cours.
     */
    public int damaged() {
        setAside.keySet().removeIf(Files::notExists);
        return setAside.size();
    }

    /**
     * Relit tous les fichiers.
     *
     * @return ce qu'il y a à dire de chaque fichier abîmé qui est encore là, trouvé maintenant ou avant, et de chaque fichier
     *         que le disque refuse de lire ou de réécrire
     */
    public synchronized List<Notice> verify() {
        List<Notice> refused = new ArrayList<>();
        for (String table : tables()) {
            for (String shard : shards(table)) {
                try {
                    readShard(table, shard);
                } catch (UncheckedIOException e) {
                    refused.add(Notice.of("data.refused", "%1$s: the disk refuses it: %2$s",
                            root.relativize(file(table, shard)), e.getCause()));
                }
            }
        }
        // Ceux que quelqu'un a retirés ne comptent plus.
        damaged();
        List<Notice> found = new ArrayList<>(setAside.values());
        found.addAll(refused);
        return found;
    }

    /** Copie datée du dossier. La copie tient le verrou : aucune écriture n'y est à moitié faite. */
    public Path snapshot(Path backupDir, int keep, long epochMillis) throws IOException {
        Path partial;
        synchronized (this) {
            recover();
            partial = Backups.copy(root, backupDir, epochMillis);
        }
        return Backups.publish(partial, keep);
    }

    private Path tableDirectory(String table) {
        return root.resolve("t_" + Names.encode(table));
    }

    private Path file(String table, String shard) {
        return tableDirectory(table).resolve("s_" + Names.encode(shard) + SUFFIX);
    }

    private static List<String> list(Path directory, String prefix, String suffix) {
        List<String> names = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {
                String name = entry.getFileName().toString();
                boolean kind = suffix.isEmpty() ? Files.isDirectory(entry) : Files.isRegularFile(entry);
                if (kind && name.startsWith(prefix) && name.endsWith(suffix)) {
                    names.add(Names.decode(name.substring(prefix.length(), name.length() - suffix.length())));
                }
            }
        } catch (NoSuchFileException e) {
            return names;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        names.sort(null);
        return names;
    }

    private static Map<ShardName, List<Transaction.Op>> group(List<Transaction.Op> ops) {
        Map<ShardName, List<Transaction.Op>> byShard = new LinkedHashMap<>();
        for (Transaction.Op op : ops) {
            byShard.computeIfAbsent(new ShardName(op.key().table(), op.key().shard()), k -> new ArrayList<>()).add(op);
        }
        return byShard;
    }

    private void apply(ShardName name, List<Transaction.Op> ops) throws IOException {
        Path file = file(name.table(), name.shard());
        Map<String, byte[]> records = load(file);
        for (Transaction.Op op : ops) {
            if (op.value() == null) {
                records.remove(op.key().id());
            } else {
                records.put(op.key().id(), op.value());
            }
        }
        write(file, records);
    }

    private void write(Path file, Map<String, byte[]> records) throws IOException {
        if (!records.isEmpty()) {
            DurableFiles.replace(file, ShardCodec.encode(records));
            return;
        }
        Files.deleteIfExists(file);
        Path directory = file.getParent();
        if (Files.isDirectory(directory)) {
            try (DirectoryStream<Path> rest = Files.newDirectoryStream(directory)) {
                if (rest.iterator().hasNext()) {
                    return;
                }
            }
            Files.delete(directory);
        }
    }

    /** Lit un fichier ; s'il est abîmé, l'original est mis de côté et ce qui reste lisible réécrit. */
    private Map<String, byte[]> load(Path file) throws IOException {
        byte[] content;
        try {
            content = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            return new TreeMap<>();
        }
        ShardCodec.Decoded decoded = ShardCodec.decode(content);
        if (decoded.damaged() != null) {
            // Copié de côté, pas déplacé : si la réécriture échoue, l'original reste là et sera retraité.
            if (!copied(file, content)) {
                Path aside = asideName(file);
                DurableFiles.replace(aside, content);
                copies.put(file, aside);
                // Dit avant de réécrire : un disque plein le tairait.
                report(aside, Notice.of("data.file", "%1$s: %2$s; original kept as %3$s, %4$s record(s) recovered",
                        root.relativize(file), decoded.damaged(), aside.getFileName(), decoded.records().size()));
            }
            hook.at("salvage");
            write(file, decoded.records());
            copies.remove(file);
        }
        return decoded.records();
    }

    /** Vrai si une réécriture ratée a déjà laissé une copie de ce même contenu : une seule suffit. */
    private boolean copied(Path file, byte[] content) throws IOException {
        Path aside = copies.get(file);
        return aside != null && Files.exists(aside) && Arrays.equals(Files.readAllBytes(aside), content);
    }

    /** Ce qu'on dit d'un fichier mis de côté sans savoir ce qui en a été repris : il l'a été avant cette ouverture. */
    private Notice left(Path aside) {
        return Notice.of("data.set_aside", "%1$s: a damaged file set aside, still there", root.relativize(aside));
    }

    private static Path asideName(Path file) {
        long now = System.currentTimeMillis();
        Path aside = file.resolveSibling(file.getFileName() + ASIDE + now);
        for (int n = 1; Files.exists(aside); n++) {
            aside = file.resolveSibling(file.getFileName() + ASIDE + now + "-" + n);
        }
        return aside;
    }

    /** Retire les fichiers provisoires, et retrouve ceux qui ont été mis de côté. */
    private void sweep() throws IOException {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            for (Path path : walk.toList()) {
                String name = path.getFileName().toString();
                if (name.endsWith(".tmp")) {
                    Files.delete(path);
                } else if (name.contains(ASIDE)) {
                    setAside.put(path, left(path));
                }
            }
        }
    }

    /** Termine une transaction journalisée restée en plan. */
    private void recover() throws IOException {
        Path journal = root.resolve(JOURNAL);
        byte[] content;
        try {
            content = Files.readAllBytes(journal);
        } catch (NoSuchFileException e) {
            return;
        }
        List<Transaction.Op> ops = decodeJournal(content);
        if (ops == null) {
            Path aside = asideName(journal);
            DurableFiles.rename(journal, aside);
            report(aside, Notice.of("data.journal", "%1$s is unreadable; kept as %2$s and not applied", JOURNAL,
                    aside.getFileName()));
            return;
        }
        for (Map.Entry<ShardName, List<Transaction.Op>> entry : group(ops).entrySet()) {
            apply(entry.getKey(), entry.getValue());
        }
        DurableFiles.delete(journal);
    }

    private static byte[] encodeJournal(List<Transaction.Op> ops) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(JOURNAL_MAGIC);
        out.writeInt(ops.size());
        for (Transaction.Op op : ops) {
            out.writeUTF(op.key().table());
            out.writeUTF(op.key().shard());
            out.writeUTF(op.key().id());
            out.writeInt(op.value() == null ? -1 : op.value().length);
            if (op.value() != null) {
                out.write(op.value());
            }
        }
        CRC32 crc = new CRC32();
        crc.update(bytes.toByteArray());
        out.writeInt((int) crc.getValue());
        return bytes.toByteArray();
    }

    /** Nul si le journal n'est pas entier et intact. */
    private static List<Transaction.Op> decodeJournal(byte[] file) {
        if (file.length < 12) {
            return null;
        }
        byte[] body = Arrays.copyOf(file, file.length - 4);
        CRC32 crc = new CRC32();
        crc.update(body);
        try {
            int stored = new DataInputStream(new ByteArrayInputStream(file, body.length, 4)).readInt();
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
            if (stored != (int) crc.getValue() || in.readInt() != JOURNAL_MAGIC) {
                return null;
            }
            int count = in.readInt();
            List<Transaction.Op> ops = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                Key key = new Key(in.readUTF(), in.readUTF(), in.readUTF());
                int length = in.readInt();
                if (length > in.available()) {
                    return null;
                }
                ops.add(new Transaction.Op(key, length < 0 ? null : in.readNBytes(length)));
            }
            return ops;
        } catch (IOException e) {
            return null;
        }
    }
}
