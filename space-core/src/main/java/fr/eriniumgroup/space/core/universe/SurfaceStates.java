package fr.eriniumgroup.space.core.universe;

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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Où en est chaque surface d'astre (table {@code surfaces}) : créée sans que personne y ait touché, ou changée par un
 * joueur ; si quelqu'un l'a visitée ; quelles lois déclarées le moteur lui a posées. Une surface qui n'est pas dans la
 * table n'a rien : le moteur n'a rien créé pour elle.
 *
 * <p>L'état ne fait que monter ({@code GENERATED} puis {@code MODIFIED}) tant que la surface a un enregistrement : un monde
 * où un joueur a bâti ne redevient jamais « intact ». C'est l'appelant qui oublie l'enregistrement ({@link #forget}) quand le
 * monde est retiré avec ses fichiers : la surface repart alors de zéro. Comme les autres registres, les changements se font
 * dans la transaction de l'appelant ; si le lot est abandonné, la mémoire revient à ce qu'elle était.
 *
 * <p>Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé par {@link #problems()}, ignoré et
 * <b>laissé tel quel sur le support</b> : ni {@link #raise}, ni {@link #forget}, ni les autres écritures ne le touchent (la
 * mémoire de la session se tient quand même à jour, le disque garde ce que le moteur plus récent y a écrit).
 *
 * <p>Deux sortes d'enregistrements, chacune dans son fragment : {@code states} (étape et visite) et {@code laws} (signature
 * des lois posées). Un fragment inconnu est signalé et laissé tel quel.
 */
public final class SurfaceStates {
    private static final String TABLE = "surfaces";
    private static final String SHARD = "states";
    private static final String LAWS_SHARD = "laws";
    /** Format 1 : l'étape seule. Format 2 : l'étape et un octet de drapeaux (bit 0 : visitée). */
    private static final int FORMAT = 2;
    private static final int LAWS_FORMAT = 1;
    private static final int VISITED = 1;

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
     * @param visited vrai si quelque chose a retenu son monde (joueur, véhicule, prise de chunks, travail, trajet) depuis sa
     *                création ; un enregistrement écrit avant que la visite soit suivie (format 1) compte comme visité : dans
     *                le doute, la surface a été vue
     */
    public record Entry(Id body, Id surface, Stage stage, boolean visited) {
    }

    private final Records store;
    private final Map<String, Entry> entries = new TreeMap<>();
    private final Map<String, String> laws = new TreeMap<>();
    private final List<Notice> problems = new ArrayList<>();
    /** Les noms dont le support garde un enregistrement qu'on ne sait pas lire : jamais récrits ni effacés. */
    private final Set<String> untouchable = new HashSet<>();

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
                    switch (shard) {
                        case SHARD -> {
                            Entry entry = Wire.read(bytes, SurfaceStates::decode);
                            entries.put(name(entry.body(), entry.surface()), entry);
                        }
                        case LAWS_SHARD -> laws.put(name, Wire.read(bytes, SurfaceStates::decodeLaws));
                        default -> throw new IOException("unknown shard " + shard);
                    }
                } catch (IOException | RuntimeException e) {
                    problems.add(Notice.of("data.surface", "surface state %1$s is unreadable and ignored: %2$s", name,
                            e.getMessage()));
                    untouchable.add(shard + "/" + name);
                }
            });
        }
    }

    /** {@return ce qui n'a pas pu être relu, une ligne par enregistrement} */
    public List<Notice> problems() {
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

    /**
     * {@return vrai si cette surface a un état et que rien n'a jamais retenu son monde depuis sa création} Une surface sans
     * état, ou dont l'état date d'avant le suivi des visites, n'est pas « jamais visitée » : on ne sait pas.
     *
     * @param body    l'astre
     * @param surface la surface
     */
    public boolean neverVisited(Id body, Id surface) {
        Entry entry = entries.get(name(body, surface));
        return entry != null && !entry.visited();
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
        // Une surface qui change est une surface dont quelqu'un s'est occupé : elle ne passe plus pour jamais visitée.
        write(before, new Entry(body, surface, stage, before != null && before.visited() || stage == Stage.MODIFIED));
        return true;
    }

    /**
     * Note que quelque chose a retenu le monde de cette surface (joueur, véhicule, prise de chunks, travail de pose, trajet) :
     * le moteur ne la tient plus pour intacte et jamais vue. Une surface sans état en reçoit un, {@code GENERATED}.
     *
     * @param body    l'astre
     * @param surface la surface
     * @return vrai si quelque chose a changé
     */
    public boolean markVisited(Id body, Id surface) {
        String name = name(body, surface);
        Entry before = entries.get(name);
        if (before != null && before.visited()) {
            return false;
        }
        write(before, new Entry(body, surface, before == null ? Stage.GENERATED : before.stage(), true));
        return true;
    }

    private void write(Entry before, Entry entry) {
        String name = name(entry.body(), entry.surface());
        Transaction write = new Transaction();
        if (!untouchable.contains(SHARD + "/" + name)) {
            write.put(new Key(TABLE, SHARD, name), Wire.bytes(out -> encode(out, entry)));
        }
        store.onRollback(() -> {
            if (before == null) {
                entries.remove(name);
            } else {
                entries.put(name, before);
            }
        });
        entries.put(name, entry);
        commit(write);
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
        String lawsBefore = laws.get(name);
        if (before == null && lawsBefore == null) {
            return false;
        }
        Transaction write = new Transaction();
        if (before != null && !untouchable.contains(SHARD + "/" + name)) {
            write.remove(new Key(TABLE, SHARD, name));
        }
        if (lawsBefore != null && !untouchable.contains(LAWS_SHARD + "/" + name)) {
            write.remove(new Key(TABLE, LAWS_SHARD, name));
        }
        store.onRollback(() -> {
            if (before != null) {
                entries.put(name, before);
            }
            if (lawsBefore != null) {
                laws.put(name, lawsBefore);
            }
        });
        entries.remove(name);
        laws.remove(name);
        commit(write);
        return true;
    }

    /**
     * {@return la signature des lois déclarées que le moteur a posées à cette surface ; vide s'il ne lui en a jamais posé}
     * Elle ne dit pas ce que le monde porte maintenant (un opérateur a pu les retirer) : elle dit ce que le moteur a déjà fait,
     * pour qu'il ne le refasse pas à chaque démarrage.
     *
     * @param body    l'astre
     * @param surface la surface
     */
    public Optional<String> lawsLaid(Id body, Id surface) {
        return Optional.ofNullable(laws.get(name(body, surface)));
    }

    /**
     * Note la signature des lois déclarées qui viennent d'être posées (ou examinées) pour cette surface.
     *
     * @param body      l'astre
     * @param surface   la surface
     * @param signature ce que les lois déclarées étaient, sous une forme comparable
     * @return vrai si quelque chose a changé
     */
    public boolean markLawsLaid(Id body, Id surface, String signature) {
        String name = name(body, surface);
        String before = laws.get(name);
        if (signature.equals(before)) {
            return false;
        }
        Transaction write = new Transaction();
        if (!untouchable.contains(LAWS_SHARD + "/" + name)) {
            write.put(new Key(TABLE, LAWS_SHARD, name), Wire.bytes(out -> {
                out.writeInt(LAWS_FORMAT);
                Wire.text(out, signature);
            }));
        }
        store.onRollback(() -> {
            if (before == null) {
                laws.remove(name);
            } else {
                laws.put(name, before);
            }
        });
        laws.put(name, signature);
        commit(write);
        return true;
    }

    private void commit(Transaction write) {
        if (!write.isEmpty()) {
            store.commit(write);
        }
    }

    private static String name(Id body, Id surface) {
        return body + "#" + surface;
    }

    private static void encode(DataOutputStream out, Entry entry) throws IOException {
        out.writeInt(FORMAT);
        Wire.id(out, entry.body());
        Wire.id(out, entry.surface());
        out.writeByte(entry.stage().ordinal());
        out.writeByte(entry.visited() ? VISITED : 0);
    }

    private static Entry decode(DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != 1 && format != FORMAT) {
            throw new IOException("unknown surface state format " + format);
        }
        Id body = Wire.id(in);
        Id surface = Wire.id(in);
        int stage = in.readUnsignedByte();
        if (stage >= Stage.values().length) {
            throw new IOException("unknown surface stage " + stage);
        }
        // Format 1 : les visites n'étaient pas suivies, on ne sait pas : visitée.
        boolean visited = format == 1 || (in.readUnsignedByte() & VISITED) != 0;
        return new Entry(body, surface, Stage.values()[stage], visited);
    }

    private static String decodeLaws(DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != LAWS_FORMAT) {
            throw new IOException("unknown surface laws format " + format);
        }
        return Wire.text(in);
    }
}
