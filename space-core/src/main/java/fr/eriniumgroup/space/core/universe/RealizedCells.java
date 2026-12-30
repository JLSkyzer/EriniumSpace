package fr.eriniumgroup.space.core.universe;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.generation.GalaxyCell;
import fr.eriniumgroup.space.core.internal.Refused;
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
 * Les cellules déjà engendrées (table {@code procedural}) : pour chaque cellule et chaque générateur qui y a fait quelque
 * chose, à quelle version de ses données. Les astres ne s'y trouvent pas : la graine les refait. Comme les autres
 * registres, les changements se font dans la transaction de l'appelant ; si le lot est abandonné, la mémoire revient à ce
 * qu'elle était. Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé par {@link #problems()},
 * ignoré et laissé tel quel.
 *
 * <p>Le premier enregistrement d'une cellule porte le nom de la cellule, les suivants {@code cellule@générateur} : un
 * monde à un seul générateur s'écrit comme avant.
 */
public final class RealizedCells {
    private static final String TABLE = "procedural";
    private static final String SHARD = "cells";
    /** Un générateur qui sert de lui-même. */
    private static final int FORMAT = 1;
    /** Un générateur qu'un mod a nommé : la même forme, un autre numéro. */
    private static final int NAMED = 2;

    /**
     * Ce qu'un générateur a engendré dans une cellule.
     *
     * @param cell      la cellule
     * @param generator le générateur qui l'a faite
     * @param version   sa {@code dataVersion()} à ce moment-là
     * @param named     faite parce qu'un mod a nommé ce générateur, et non parce qu'il sert de lui-même
     */
    public record Entry(GalaxyCell cell, Id generator, int version, boolean named) {

        /**
         * Une cellule faite par un générateur qui sert de lui-même.
         *
         * @param cell      la cellule
         * @param generator le générateur qui l'a faite
         * @param version   sa version
         */
        public Entry(GalaxyCell cell, Id generator, int version) {
            this(cell, generator, version, false);
        }
    }

    private final Records store;
    private final Map<GalaxyCell, TreeMap<Id, Entry>> entries = new TreeMap<>();
    /** Le nom sous lequel chaque enregistrement relu ou écrit est rangé. */
    private final Map<GalaxyCell, TreeMap<Id, String>> names = new TreeMap<>();
    /** Tous les noms pris, ceux des enregistrements illisibles compris : on n'écrit pas dessus. */
    private final Set<String> taken = new HashSet<>();
    private final List<Notice> problems = new ArrayList<>();

    /**
     * Relit les cellules écrites.
     *
     * @param store le magasin
     */
    public RealizedCells(Records store) {
        this.store = store;
        for (String shard : store.shards(TABLE)) {
            new TreeMap<>(store.readShard(TABLE, shard)).forEach((name, bytes) -> {
                taken.add(name);
                try {
                    int at = name.indexOf('@');
                    GalaxyCell cell = GalaxyCell.parse(at < 0 ? name : name.substring(0, at));
                    Entry entry = Wire.read(bytes, in -> decode(cell, in));
                    if (entries.computeIfAbsent(cell, key -> new TreeMap<>()).putIfAbsent(entry.generator(), entry) != null) {
                        problems.add(Notice.of("data.cell_repeat",
                                "procedural cell %1$s repeats the generator %2$s and is ignored", name,
                                entry.generator()));
                    } else {
                        names.computeIfAbsent(cell, key -> new TreeMap<>()).put(entry.generator(), name);
                    }
                } catch (IOException | RuntimeException e) {
                    problems.add(Notice.of("data.cell", "procedural cell %1$s is unreadable and ignored: %2$s", name,
                            e.getMessage()));
                }
            });
        }
    }

    /** {@return ce qui n'a pas pu être relu, une ligne par enregistrement} */
    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    /** {@return le nombre de cellules engendrées, quel que soit le nombre de générateurs de chacune} */
    public int size() {
        return entries.size();
    }

    /**
     * {@return si quelque chose a été engendré dans cette cellule}
     *
     * @param cell la cellule
     */
    public boolean contains(GalaxyCell cell) {
        return entries.containsKey(cell);
    }

    /**
     * {@return le premier enregistrement de cette cellule, par identifiant de générateur}
     *
     * @param cell la cellule
     */
    public Optional<Entry> get(GalaxyCell cell) {
        return at(cell).stream().findFirst();
    }

    /**
     * {@return ce qui a été fait dans cette cellule, un enregistrement par générateur, par identifiant}
     *
     * @param cell la cellule
     */
    public List<Entry> at(GalaxyCell cell) {
        TreeMap<Id, Entry> found = entries.get(cell);
        return found == null ? List.of() : List.copyOf(found.values());
    }

    /**
     * {@return l'enregistrement de ce générateur dans cette cellule}
     *
     * @param cell      la cellule
     * @param generator le générateur
     */
    public Optional<Entry> get(GalaxyCell cell, Id generator) {
        TreeMap<Id, Entry> found = entries.get(cell);
        return found == null ? Optional.empty() : Optional.ofNullable(found.get(generator));
    }

    /** {@return tous les enregistrements, par cellules croissantes puis par générateur} */
    public List<Entry> all() {
        List<Entry> all = new ArrayList<>();
        entries.values().forEach(found -> all.addAll(found.values()));
        return List.copyOf(all);
    }

    /**
     * Retient ce qu'un générateur a engendré dans une cellule (un enregistrement déjà là est remplacé).
     *
     * @param entry le générateur et sa version
     * @param max   le plus de cellules retenues, 0 ou moins pour aucune limite
     * @throws Refused {@code LIMIT_REACHED} si la cellule est nouvelle et dépasserait la limite ; rien n'est changé
     */
    public void add(Entry entry, int max) {
        GalaxyCell cell = entry.cell();
        if (max > 0 && !entries.containsKey(cell) && entries.size() >= max) {
            throw new Refused(Refused.Reason.LIMIT_REACHED,
                    "the universe already has " + entries.size() + " procedural cells, at most " + max
                            + " (procedural.maxCells)");
        }
        String name = names.getOrDefault(cell, new TreeMap<>()).get(entry.generator());
        if (name == null) {
            name = taken.contains(cell.key()) ? cell.key() + "@" + entry.generator() : cell.key();
        }
        Transaction write = new Transaction().put(new Key(TABLE, SHARD, name), Wire.bytes(out -> encode(out, entry)));
        remember(cell, entry.generator(), name);
        entries.computeIfAbsent(cell, key -> new TreeMap<>()).put(entry.generator(), entry);
        names.computeIfAbsent(cell, key -> new TreeMap<>()).put(entry.generator(), name);
        taken.add(name);
        store.commit(write);
    }

    /** Si le lot en cours est abandonné, cet enregistrement revient à ce qu'il est maintenant. */
    private void remember(GalaxyCell cell, Id generator, String name) {
        Entry before = get(cell, generator).orElse(null);
        boolean wasTaken = taken.contains(name);
        store.onRollback(() -> {
            if (before != null) {
                entries.get(cell).put(generator, before);
                return;
            }
            forget(entries, cell, generator);
            forget(names, cell, generator);
            if (!wasTaken) {
                taken.remove(name);
            }
        });
    }

    private static <T> void forget(Map<GalaxyCell, TreeMap<Id, T>> map, GalaxyCell cell, Id generator) {
        TreeMap<Id, T> found = map.get(cell);
        if (found != null) {
            found.remove(generator);
            if (found.isEmpty()) {
                map.remove(cell);
            }
        }
    }

    private static void encode(DataOutputStream out, Entry entry) throws IOException {
        out.writeInt(entry.named() ? NAMED : FORMAT);
        Wire.id(out, entry.generator());
        out.writeInt(entry.version());
    }

    private static Entry decode(GalaxyCell cell, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT && format != NAMED) {
            throw new IOException("unknown procedural cell format " + format);
        }
        return new Entry(cell, Wire.id(in), in.readInt(), format == NAMED);
    }
}
