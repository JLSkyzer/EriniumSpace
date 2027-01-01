package fr.eriniumgroup.space.core.integrity;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.integrity.IntegrityRecord.Part;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ce qui est écrit des choses abîmées (table {@code integrity}) : une chose intacte n'y est pas. Le registre ne sait ni de
 * quoi elles sont faites ni si elles existent encore.
 *
 * <p>Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé et laissé tel quel : sa chose est
 * {@link #unknown}, jusqu'à ce qu'on la retire.
 */
public final class IntegrityRegistry {
    private static final String TABLE = "integrity";
    private static final int FORMAT = 1;

    private final Records store;
    private final Map<Ref, IntegrityRecord> damaged = new HashMap<>();
    /** Ceux qu'on ne sait pas lire, par clé d'enregistrement. */
    private final Map<String, Notice> unread = new LinkedHashMap<>();

    /** @param now l'heure d'univers : rien ne peut avoir été écrit après elle */
    public IntegrityRegistry(Records store, double now) {
        this.store = store;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((name, bytes) -> load(name, bytes, now));
        }
    }

    private void load(String name, byte[] bytes, double now) {
        try {
            Ref thing = thing(name);
            Blob record = Wire.read(bytes, Wire::data);
            if (record.version() > FORMAT) {
                unread.put(name, problem(name, Notice.of("data.integrity.newer", "was written by a newer version (%1$s)",
                        record.version())));
                return;
            }
            if (record.version() != FORMAT) {
                throw new IOException("unknown format " + record.version());
            }
            Map<String, Part> parts = new LinkedHashMap<>();
            Wire.read(record.bytes(), IntegrityRegistry::parts).forEach((part, written) ->
                    parts.put(part, written.before(now)));
            damaged.put(thing, new IntegrityRecord(parts));
        } catch (IOException | RuntimeException e) {
            unread.put(name, problem(name, Notice.of("data.integrity.unreadable", "is unreadable: %1$s", e.getMessage())));
        }
    }

    private static Notice problem(String name, Notice why) {
        return Notice.of("data.integrity", "integrity of %1$s %2$s, it is kept as it is", name, why);
    }

    private static Map<String, Part> parts(DataInputStream in) throws IOException {
        int count = in.readInt();
        Map<String, Part> parts = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            parts.put(Wire.text(in), new Part(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(),
                    in.readDouble(), in.readDouble()));
        }
        return parts;
    }

    /** {@return ce qui n'a pas pu être lu, une ligne par enregistrement} */
    public List<Notice> problems() {
        return new ArrayList<>(unread.values());
    }

    /** {@return les choses dont quelque chose est écrit, et se lit} */
    public List<Ref> things() {
        return List.copyOf(damaged.keySet());
    }

    /** {@return ce qui est écrit de cette chose ; intacte si rien ne l'est} */
    public IntegrityRecord get(Ref thing) {
        return damaged.getOrDefault(thing, IntegrityRecord.INTACT);
    }

    /** {@return si quelque chose est écrit de cette chose, lisible ou non} */
    public boolean has(Ref thing) {
        return damaged.containsKey(thing) || unknown(thing);
    }

    /** {@return vrai si quelque chose est écrit de cette chose, qu'on ne sait pas lire} */
    public boolean unknown(Ref thing) {
        return !unread.isEmpty() && unread.containsKey(key(thing).id());
    }

    /**
     * Écrit l'état d'une chose ; intacte, elle n'est plus écrite.
     *
     * @throws IllegalStateException si ce qui en est écrit ne se lit pas : il serait perdu
     */
    public void put(Ref thing, IntegrityRecord record) {
        if (unknown(thing)) {
            throw new IllegalStateException("what is written of " + thing + " cannot be read");
        }
        if (get(thing).equals(record)) {
            return;
        }
        byte[] bytes = record.isIntact() ? null : encode(record);
        remember(thing);
        if (bytes == null) {
            damaged.remove(thing);
            store.commit(new Transaction().remove(key(thing)));
        } else {
            damaged.put(thing, record);
            store.commit(new Transaction().put(key(thing), bytes));
        }
    }

    /** Oublie cette chose, ce qu'on ne sait pas lire compris. */
    public void remove(Ref thing) {
        Key key = key(thing);
        Notice problem = unread.get(key.id());
        if (problem != null) {
            store.onRollback(() -> unread.put(key.id(), problem));
            unread.remove(key.id());
            store.commit(new Transaction().remove(key));
        } else {
            put(thing, IntegrityRecord.INTACT);
        }
    }

    /** L'heure d'univers vient d'être changée d'autant : chaque chose reprend où elle en était. */
    public void shift(double seconds) {
        for (Map.Entry<Ref, IntegrityRecord> entry : List.copyOf(damaged.entrySet())) {
            Map<String, Part> parts = new LinkedHashMap<>();
            entry.getValue().parts().forEach((name, part) -> parts.put(name, part.shifted(seconds)));
            put(entry.getKey(), new IntegrityRecord(parts));
        }
    }

    /** Si le lot en cours est abandonné, cette chose redevient ce qu'elle est maintenant. */
    private void remember(Ref thing) {
        IntegrityRecord before = damaged.get(thing);
        store.onRollback(() -> {
            if (before == null) {
                damaged.remove(thing);
            } else {
                damaged.put(thing, before);
            }
        });
    }

    private static byte[] encode(IntegrityRecord record) {
        byte[] parts = Wire.bytes(out -> {
            out.writeInt(record.parts().size());
            for (Map.Entry<String, Part> entry : record.parts().entrySet()) {
                Part part = entry.getValue();
                Wire.text(out, entry.getKey());
                out.writeDouble(part.points());
                out.writeDouble(part.max());
                out.writeDouble(part.speed());
                out.writeDouble(part.delay());
                out.writeDouble(part.since());
                out.writeDouble(part.hitAt());
            }
        });
        return Wire.bytes(out -> Wire.data(out, new Blob(FORMAT, parts)));
    }

    /** Le genre de chose, une espace, sa clé : un identifiant ne contient pas d'espace. */
    private static Key key(Ref thing) {
        return new Key(TABLE, thing.kind().path() + "-" + Integer.toHexString(thing.key().hashCode() & 15),
                thing.kind() + " " + thing.key());
    }

    private static Ref thing(String name) {
        int space = name.indexOf(' ');
        if (space < 0) {
            throw new IllegalArgumentException("not the name of a thing");
        }
        return new Ref(Id.parse(name.substring(0, space)), name.substring(space + 1));
    }
}
