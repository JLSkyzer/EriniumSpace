package fr.eriniumgroup.space.core.dimensions;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Les mondes que le moteur connaît et leur sauvegarde (table {@code dimensions}). Peu d'enregistrements : un seul
 * fragment, tout est gardé en mémoire.
 *
 * <p>Comme les autres registres, les changements se font dans la transaction de l'appelant ; si le lot est abandonné,
 * la mémoire revient à ce qu'elle était. Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé
 * par {@link #problems()}, ignoré et laissé tel quel.
 */
public final class DimensionRegistry {
    private static final String TABLE = "dimensions";
    private static final String SHARD = "all";
    private static final int FORMAT = 1;

    private final Records store;
    private final Map<Id, DimensionRecord> records = new TreeMap<>();
    private final List<Notice> problems = new ArrayList<>();

    /**
     * Relit les mondes écrits.
     *
     * @param store le magasin
     */
    public DimensionRegistry(Records store) {
        this.store = store;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((name, bytes) -> {
                try {
                    Id key = Id.parse(name);
                    records.put(key, Wire.read(bytes, in -> decode(key, in)));
                } catch (IOException | RuntimeException e) {
                    problems.add(Notice.of("data.dimension", "dimension %1$s is unreadable and ignored: %2$s", name,
                            e.getMessage()));
                }
            });
        }
    }

    /** {@return ce qui n'a pas pu être relu, une ligne par enregistrement} */
    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    /**
     * {@return le monde connu sous cette clé}
     *
     * @param key la clé
     */
    public Optional<DimensionRecord> get(Id key) {
        return Optional.ofNullable(records.get(key));
    }

    /** {@return tous les mondes connus, par clé} */
    public Collection<DimensionRecord> all() {
        return List.copyOf(records.values());
    }

    /**
     * Ajoute ou remplace un monde.
     *
     * @param record le monde
     */
    public void put(DimensionRecord record) {
        Transaction write = new Transaction().put(key(record.key()), Wire.bytes(out -> encode(out, record)));
        remember(record.key());
        records.put(record.key(), record);
        store.commit(write);
    }

    /**
     * Oublie un monde ; sans effet s'il n'est pas connu.
     *
     * @param key sa clé
     */
    public void remove(Id key) {
        if (!records.containsKey(key)) {
            return;
        }
        Transaction write = new Transaction().remove(key(key));
        remember(key);
        records.remove(key);
        store.commit(write);
    }

    /** Si le lot en cours est abandonné, ce monde revient à ce qu'il est maintenant. */
    private void remember(Id key) {
        DimensionRecord before = records.get(key);
        store.onRollback(() -> {
            if (before == null) {
                records.remove(key);
            } else {
                records.put(key, before);
            }
        });
    }

    private static Key key(Id id) {
        return new Key(TABLE, SHARD, id.toString());
    }

    private static void encode(DataOutputStream out, DimensionRecord record) throws IOException {
        out.writeInt(FORMAT);
        Wire.text(out, record.origin().name());
        Wire.text(out, record.phase().name());
        out.writeLong(record.seed());
        Wire.blob(out, record.stem());
        law(out, record.clock());
        law(out, record.weather());
        Wire.blob(out, record.levelData());
        Wire.text(out, record.aside());
        out.writeDouble(record.createdAt());
    }

    private static DimensionRecord decode(Id key, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown dimension format " + format);
        }
        Origin origin = named(Origin.class, Wire.text(in));
        Phase phase = named(Phase.class, Wire.text(in));
        long seed = in.readLong();
        byte[] stem = Wire.blob(in);
        Law clock = law(in);
        Law weather = law(in);
        byte[] levelData = Wire.blob(in);
        String aside = Wire.text(in);
        return new DimensionRecord(key, origin, phase, seed, stem, clock, weather, levelData, aside, in.readDouble());
    }

    private static void law(DataOutputStream out, Law law) throws IOException {
        out.writeBoolean(law != null);
        if (law != null) {
            Wire.id(out, law.id());
            out.writeInt(law.version());
            Wire.blob(out, law.params());
        }
    }

    private static Law law(DataInputStream in) throws IOException {
        return in.readBoolean() ? new Law(Wire.id(in), in.readInt(), Wire.blob(in)) : null;
    }

    private static <E extends Enum<E>> E named(Class<E> type, String name) throws IOException {
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException e) {
            throw new IOException("unknown " + type.getSimpleName().toLowerCase() + " '" + name + "'");
        }
    }
}
