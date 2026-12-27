package fr.eriniumgroup.space.core.universe;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Où en est chaque surface d'astre (table {@code surfaces}) : créée sans que personne y ait touché, ou changée par un
 * joueur. Une surface qui n'est pas dans la table n'a rien : le moteur n'a rien créé pour elle.
 *
 * <p>L'état ne fait que monter ({@code GENERATED} puis {@code MODIFIED}) : un monde où un joueur a bâti ne redevient jamais
 * « intact ». Comme les autres registres, les changements se font dans la transaction de l'appelant ; si le lot est
 * abandonné, la mémoire revient à ce qu'elle était. Un enregistrement illisible, ou écrit par un moteur plus récent, est
 * signalé par {@link #problems()}, ignoré et laissé tel quel sur le support.
 */
public final class SurfaceStates {
    private static final String TABLE = "surfaces";
    private static final String SHARD = "states";
    private static final int FORMAT = 1;

    /** Où en est une surface dont le moteur a quelque chose à dire. Les noms sont ceux de l'API. */
    public enum Stage {
        /** Le monde de la surface a été créé, personne n'a rien changé dedans. */
        GENERATED,
        /** Un joueur, ou un mod, y a changé quelque chose : le moteur ne le régénère ni ne le retire jamais. */
        MODIFIED
    }

    /**
     * Une surface qui a un état.
     *
     * @param body    l'astre
     * @param surface la surface de cet astre
     * @param stage   son état
     */
    public record Entry(Id body, Id surface, Stage stage) {
    }

    private final Records store;
    private final Map<String, Entry> entries = new TreeMap<>();
    private final List<String> problems = new ArrayList<>();

    /**
     * Relit les états écrits.
     *
     * @param store le magasin
     */
    public SurfaceStates(Records store) {
        this.store = store;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((name, bytes) -> {
                try {
                    Entry entry = Wire.read(bytes, SurfaceStates::decode);
                    entries.put(name(entry.body(), entry.surface()), entry);
                } catch (IOException | RuntimeException e) {
                    problems.add("surface state " + name + " is unreadable and ignored: " + e.getMessage());
                }
            });
        }
    }

    /** {@return ce qui n'a pas pu être relu, une ligne par enregistrement} */
    public List<String> problems() {
        return List.copyOf(problems);
    }

    /** {@return le nombre de surfaces qui ont un état} */
    public int size() {
        return entries.size();
    }

    /**
     * {@return l'état de cette surface ; vide si le moteur n'a rien créé pour elle}
     *
     * @param body    l'astre
     * @param surface la surface
     */
    public Optional<Stage> get(Id body, Id surface) {
        return Optional.ofNullable(entries.get(name(body, surface))).map(Entry::stage);
    }

    /** {@return tous les états, par nom} */
    public List<Entry> all() {
        return List.copyOf(entries.values());
    }

    /**
     * Fait monter l'état d'une surface jusqu'à {@code stage} au moins : un état plus avancé reste.
     *
     * @param body    l'astre
     * @param surface la surface
     * @param stage   l'état voulu
     * @return vrai si quelque chose a changé
     */
    public boolean raise(Id body, Id surface, Stage stage) {
        String name = name(body, surface);
        Entry before = entries.get(name);
        if (before != null && before.stage().compareTo(stage) >= 0) {
            return false;
        }
        Entry entry = new Entry(body, surface, stage);
        Transaction write = new Transaction().put(new Key(TABLE, SHARD, name), Wire.bytes(out -> encode(out, entry)));
        store.onRollback(() -> {
            if (before == null) {
                entries.remove(name);
            } else {
                entries.put(name, before);
            }
        });
        entries.put(name, entry);
        store.commit(write);
        return true;
    }

    /**
     * Oublie l'état d'une surface (son monde a été retiré avec ses fichiers).
     *
     * @param body    l'astre
     * @param surface la surface
     * @return vrai si elle en avait un
     */
    public boolean forget(Id body, Id surface) {
        String name = name(body, surface);
        Entry before = entries.get(name);
        if (before == null) {
            return false;
        }
        Transaction write = new Transaction().remove(new Key(TABLE, SHARD, name));
        store.onRollback(() -> entries.put(name, before));
        entries.remove(name);
        store.commit(write);
        return true;
    }

    private static String name(Id body, Id surface) {
        return body + "#" + surface;
    }

    private static void encode(DataOutputStream out, Entry entry) throws IOException {
        out.writeInt(FORMAT);
        Wire.id(out, entry.body());
        Wire.id(out, entry.surface());
        out.writeByte(entry.stage().ordinal());
    }

    private static Entry decode(DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown surface state format " + format);
        }
        Id body = Wire.id(in);
        Id surface = Wire.id(in);
        int stage = in.readUnsignedByte();
        if (stage >= Stage.values().length) {
            throw new IOException("unknown surface stage " + stage);
        }
        return new Entry(body, surface, Stage.values()[stage]);
    }
}
