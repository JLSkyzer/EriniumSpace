package fr.eriniumgroup.space.core.storage;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Ce qu'un registre du moteur lit et écrit. */
public interface Records {

    default Optional<byte[]> get(Key key) {
        return Optional.ofNullable(readShard(key.table(), key.shard()).get(key.id()));
    }

    Map<String, byte[]> readShard(String table, String shard);

    List<String> tables();

    List<String> shards(String table);

    /** Toutes les écritures ou aucune ; quand elles atteignent le disque dépend de l'implémentation. */
    void commit(Transaction transaction);

    /** Comme {@link #commit}, sans attendre la prochaine écriture groupée. */
    default void commitNow(Transaction transaction) {
        commit(transaction);
    }

    /**
     * Ce qu'il faudra défaire en mémoire si le lot en cours est abandonné ; sans lot, ne fait rien. Un registre
     * l'appelle avant chaque changement de ce qu'il garde en mémoire : le magasin ne défait que ses écritures.
     * {@code undo} ne remet que la mémoire et n'écrit rien.
     */
    default void onRollback(Runnable undo) {
    }

    /** Lit et écrit directement le support, sans mémoire devant lui. */
    static Records direct(StorageBackend backend) {
        return new Records() {
            @Override
            public Map<String, byte[]> readShard(String table, String shard) {
                return backend.read(table, shard);
            }

            @Override
            public List<String> tables() {
                return backend.tables();
            }

            @Override
            public List<String> shards(String table) {
                return backend.shards(table);
            }

            @Override
            public void commit(Transaction transaction) {
                backend.commit(transaction);
            }
        };
    }
}
