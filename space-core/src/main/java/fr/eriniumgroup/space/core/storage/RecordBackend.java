package fr.eriniumgroup.space.core.storage;

import fr.eriniumgroup.space.core.Notice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Le support fourni : des fichiers, par {@link RecordStore}. */
public final class RecordBackend implements StorageBackend {
    private final RecordStore store;

    private RecordBackend(RecordStore store) {
        this.store = store;
    }

    public static RecordBackend open(Path directory) throws IOException {
        return new RecordBackend(RecordStore.open(directory));
    }

    public static RecordBackend open(Path directory, CommitHook hook) throws IOException {
        return new RecordBackend(RecordStore.open(directory, hook));
    }

    /** @param onProblem voir {@link #onProblem} ; il entend aussi ce qu'une ouverture a trouvé avant d'échouer */
    public static RecordBackend open(Path directory, CommitHook hook, Consumer<Notice> onProblem) throws IOException {
        return new RecordBackend(RecordStore.open(directory, hook, onProblem));
    }

    @Override
    public Map<String, byte[]> read(String table, String shard) {
        return store.readShard(table, shard);
    }

    @Override
    public void commit(Transaction transaction) {
        store.commit(transaction);
    }

    @Override
    public List<String> tables() {
        return store.tables();
    }

    @Override
    public List<String> shards(String table) {
        return store.shards(table);
    }

    /** Les fichiers trouvés abîmés depuis l'ouverture. */
    public List<Notice> problems() {
        return store.problems();
    }

    /** À qui dire chaque fichier trouvé abîmé, une seule fois ; ceux que personne n'a entendus sont dits aussitôt. */
    public void onProblem(Consumer<Notice> listener) {
        store.onProblem(listener);
    }

    /** Combien de fichiers abîmés, mis de côté cette fois ou une autre, sont encore là. */
    public int damaged() {
        return store.damaged();
    }

    /** Relit tout, et rend ce qu'il y a à dire de chaque fichier abîmé encore là. */
    public List<Notice> verify() {
        return store.verify();
    }

    /** Copie datée des données ; les écritures attendent sa fin. */
    public Path snapshot(Path backupDirectory, int keep, long epochMillis) throws IOException {
        return store.snapshot(backupDirectory, keep, epochMillis);
    }
}
