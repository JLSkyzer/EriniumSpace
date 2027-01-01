package fr.eriniumgroup.space.core.storage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Les données en mémoire devant le support. Une écriture se relit aussitôt et atteint le support au prochain vidage,
 * tout ce qui attend partant dans <strong>une seule</strong> transaction : un arrêt brutal n'en garde pas la moitié.
 * Utilisable de plusieurs fils ; un lot appartient au fil qui l'a ouvert.
 *
 * <p>Ce qui a été lu reste en mémoire jusqu'à la fermeture.
 */
public final class CachedStore implements Records {
    private record ShardName(String table, String shard) {
    }

    /** Les écritures d'un lot en cours ; une valeur {@code null} est une suppression. */
    private static final class Batch {
        final Thread owner = Thread.currentThread();
        LinkedHashMap<Key, byte[]> writes = new LinkedHashMap<>();
        final List<Runnable> rollbacks = new ArrayList<>();
        final List<Runnable> after = new ArrayList<>();
        boolean immediate;
    }

    private final StorageBackend backend;
    private final Executor writer;
    private final Map<ShardName, Map<String, byte[]>> cache = new HashMap<>();
    private LinkedHashMap<Key, byte[]> pending = new LinkedHashMap<>();
    private volatile Batch batch;
    private UnaryOperator<Runnable> carried = UnaryOperator.identity();
    private final AtomicBoolean scheduled = new AtomicBoolean();
    /** Le numéro de la dernière écriture, et de la dernière que le support a reçue. */
    private long written;
    private long saved;
    /** Combien d'écritures en attente les lots ouverts dans un lot ont recopiées. */
    private long copied;
    /** Un seul vidage à la fois, pour que les lots atteignent le support dans l'ordre. */
    private final Object writing = new Object();
    private volatile Consumer<RuntimeException> onFailure = failure -> {
    };

    public CachedStore(StorageBackend backend, Executor writer) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.writer = Objects.requireNonNull(writer, "writer");
    }

    /** Où vont les échecs qui ne sont pas levés vers l'appelant. */
    public void onFailure(Consumer<RuntimeException> listener) {
        onFailure = Objects.requireNonNull(listener, "listener");
    }

    @Override
    public synchronized Map<String, byte[]> readShard(String table, String shard) {
        Map<String, byte[]> view = new TreeMap<>(shard(new ShardName(table, shard)));
        Batch current = mine();
        if (current != null) {
            current.writes.forEach((key, value) -> {
                if (key.table().equals(table) && key.shard().equals(shard)) {
                    apply(view, key.id(), value);
                }
            });
        }
        view.replaceAll((id, value) -> value.clone());
        return view;
    }

    @Override
    public synchronized List<String> tables() {
        TreeSet<String> names = new TreeSet<>(backend.tables());
        cache.keySet().forEach(name -> names.add(name.table()));
        Batch current = mine();
        if (current != null) {
            current.writes.keySet().forEach(key -> names.add(key.table()));
        }
        names.removeIf(table -> shards(table).isEmpty());
        return new ArrayList<>(names);
    }

    @Override
    public synchronized List<String> shards(String table) {
        TreeSet<String> names = new TreeSet<>(backend.shards(table));
        cache.keySet().stream().filter(name -> name.table().equals(table)).forEach(name -> names.add(name.shard()));
        Batch current = mine();
        if (current != null) {
            current.writes.keySet().stream().filter(key -> key.table().equals(table))
                    .forEach(key -> names.add(key.shard()));
        }
        // Ce qui n'est pas en mémoire est tel que le support le dit ; le reste se vérifie.
        names.removeIf(shard -> (cache.containsKey(new ShardName(table, shard)) || current != null)
                && readShard(table, shard).isEmpty());
        return new ArrayList<>(names);
    }

    @Override
    public synchronized void commit(Transaction transaction) {
        Batch current = mine();
        for (Transaction.Op op : transaction.ops) {
            if (current != null) {
                current.writes.put(op.key(), op.value());
            } else {
                store(op.key(), op.value());
            }
        }
    }

    /**
     * Écrit tout de suite, sauf dans un lot, qui devient alors immédiat. Un échec est signalé sans être levé : la donnée
     * reste en attente, et la mémoire de l'appelant d'accord avec celle-ci.
     */
    @Override
    public void commitNow(Transaction transaction) {
        commit(transaction);
        Batch current = mine();
        if (current != null) {
            current.immediate = true;
            return;
        }
        try {
            flush();
        } catch (RuntimeException e) {
            onFailure.accept(e);
        }
    }

    /**
     * Des écritures qui forment un tout : si {@code work} lève, aucune n'est gardée. Un lot ouvert dans un lot en fait
     * partie.
     *
     * @param immediate vrai pour que le support les ait avant le retour
     * @throws java.io.UncheckedIOException si un lot immédiat ne s'écrit pas ; ses écritures restent en attente
     */
    public void batch(boolean immediate, Runnable work) {
        batch(immediate, () -> {
            work.run();
            return null;
        });
    }

    public <T> T batch(boolean immediate, Supplier<T> work) {
        Batch outer = mine();
        if (outer != null) {
            return nested(outer, immediate, work);
        }
        Batch current = new Batch();
        current.immediate = immediate;
        synchronized (this) {
            if (batch != null) {
                throw new IllegalStateException("another thread holds a batch");
            }
            batch = current;
        }
        boolean done = false;
        T result;
        try {
            result = work.get();
            done = true;
        } finally {
            synchronized (this) {
                batch = null;
                if (done) {
                    current.writes.forEach(this::store);
                }
            }
            if (!done) {
                rollback(current, 0);
            }
        }
        // Le lot est acquis, que le support le prenne maintenant ou au prochain vidage.
        current.after.forEach(this::run);
        if (current.immediate) {
            flush();
        }
        return result;
    }

    private <T> T nested(Batch outer, boolean immediate, Supplier<T> work) {
        copied += outer.writes.size();
        LinkedHashMap<Key, byte[]> saved = new LinkedHashMap<>(outer.writes);
        int rollbacks = outer.rollbacks.size();
        int after = outer.after.size();
        boolean done = false;
        try {
            T result = work.get();
            outer.immediate |= immediate;
            done = true;
            return result;
        } finally {
            if (!done) {
                outer.writes = saved;
                outer.after.subList(after, outer.after.size()).clear();
                rollback(outer, rollbacks);
            }
        }
    }

    @Override
    public void onRollback(Runnable undo) {
        Batch current = mine();
        if (current != null) {
            current.rollbacks.add(undo);
        }
    }

    /**
     * Ce qui ne se défait pas, comme effacer des fichiers à côté du magasin : fait quand le lot en cours est acquis,
     * jamais s'il est abandonné ; sans lot, tout de suite.
     */
    public void afterCommit(Runnable work) {
        Batch current = mine();
        if (current != null) {
            current.after.add(carried.apply(work));
        } else {
            run(work);
        }
    }

    /**
     * Ce qui entoure désormais chaque suite de lot, demandé au moment où on l'inscrit : ce qu'elle fait est la suite de ce
     * qui se passait alors, et non de ce qui se passe quand le lot finit. Rien par défaut.
     */
    public void carrying(UnaryOperator<Runnable> around) {
        carried = around;
    }

    private void rollback(Batch from, int keep) {
        while (from.rollbacks.size() > keep) {
            run(from.rollbacks.remove(from.rollbacks.size() - 1));
        }
    }

    /** Une suite de lot qui échoue ne prive pas les autres. */
    private void run(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            onFailure.accept(e);
        }
    }

    /**
     * Écrit ce qui attend et revient quand c'est fait.
     *
     * @throws java.io.UncheckedIOException si le support refuse ; rien n'est perdu
     */
    public void flush() {
        synchronized (writing) {
            LinkedHashMap<Key, byte[]> taken;
            long upTo;
            synchronized (this) {
                if (pending.isEmpty()) {
                    return;
                }
                taken = pending;
                upTo = written;
                pending = new LinkedHashMap<>();
            }
            Transaction transaction = new Transaction();
            taken.forEach((key, value) -> {
                if (value == null) {
                    transaction.remove(key);
                } else {
                    transaction.put(key, value);
                }
            });
            try {
                backend.commit(transaction);
            } catch (RuntimeException e) {
                synchronized (this) {
                    // Ce qui a été écrit depuis l'emporte sur ce qu'on remet en attente.
                    taken.putAll(pending);
                    pending = taken;
                }
                throw e;
            }
            synchronized (this) {
                saved = upTo;
            }
        }
    }

    /** {@return si des écritures attendent encore le support : rien ne les a encore forcées jusqu'à lui} */
    public synchronized boolean hasPending() {
        return !pending.isEmpty();
    }

    /** {@return le numéro de la dernière écriture, pour demander plus tard à {@link #saved} si elle a atteint le support} */
    public synchronized long written() {
        return written;
    }

    /** {@return si le support a tout reçu jusqu'à cette écriture} */
    public synchronized boolean saved(long mark) {
        return mark <= saved;
    }

    /** Demande un vidage au fil d'écriture ; un échec y est signalé, et les données attendent le suivant. */
    public void flushLater() {
        if (scheduled.compareAndSet(false, true)) {
            writer.execute(() -> {
                scheduled.set(false);
                try {
                    flush();
                } catch (RuntimeException e) {
                    onFailure.accept(e);
                }
            });
        }
    }

    /**
     * {@return si ce fil est dans un lot} En ouvrir un autre dedans recopie tout ce que le premier a écrit : ce qui se
     * répète, comme un changement par objet, s'en passe quand il n'a rien à défaire seul.
     */
    public boolean inBatch() {
        return mine() != null;
    }

    /** {@return combien d'écritures les lots ouverts dans un lot ont recopiées depuis l'ouverture, pour les essais} */
    public long copied() {
        return copied;
    }

    private Batch mine() {
        Batch current = batch;
        return current != null && current.owner == Thread.currentThread() ? current : null;
    }

    private synchronized void store(Key key, byte[] value) {
        apply(shard(new ShardName(key.table(), key.shard())), key.id(), value);
        pending.put(key, value);
        written++;
    }

    /** Lu du support une fois, avant la première écriture : la mémoire est ensuite la vérité. */
    private Map<String, byte[]> shard(ShardName name) {
        return cache.computeIfAbsent(name, n -> new TreeMap<>(backend.read(n.table(), n.shard())));
    }

    private static void apply(Map<String, byte[]> records, String id, byte[] value) {
        if (value == null) {
            records.remove(id);
        } else {
            records.put(id, value);
        }
    }
}
