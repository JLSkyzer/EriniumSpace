package fr.eriniumgroup.space.core.universe;

import fr.eriniumgroup.space.core.Id;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Les cellules déjà engendrées (table {@code procedural}) : pour chacune, quel générateur l'a faite et à quelle version
 * de ses données. Les astres ne s'y trouvent pas : la graine les refait. Comme les autres registres, les changements se
 * font dans la transaction de l'appelant ; si le lot est abandonné, la mémoire revient à ce qu'elle était. Un
 * enregistrement illisible, ou écrit par un moteur plus récent, est signalé par {@link #problems()}, ignoré et laissé
 * tel quel.
 */
public final class RealizedCells {
    private static final String TABLE = "procedural";
    private static final String SHARD = "cells";
    private static final int FORMAT = 1;

    /**
     * Une cellule engendrée.
     *
     * @param cell      la cellule
     * @param generator le générateur qui l'a faite
     * @param version   sa {@code dataVersion()} à ce moment-là
     */
    public record Entry(GalaxyCell cell, Id generator, int version) {
    }

    private final Records store;
    private final Map<GalaxyCell, Entry> entries = new TreeMap<>();
    private final List<String> problems = new ArrayList<>();

    /**
     * Relit les cellules écrites.
     *
     * @param store le magasin
     */
    public RealizedCells(Records store) {
        this.store = store;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((name, bytes) -> {
                try {
                    GalaxyCell cell = GalaxyCell.parse(name);
                    entries.put(cell, Wire.read(bytes, in -> decode(cell, in)));
                } catch (IOException | RuntimeException e) {
                    problems.add("procedural cell " + name + " is unreadable and ignored: " + e.getMessage());
                }
            });
        }
    }

    /** {@return ce qui n'a pas pu être relu, une ligne par enregistrement} */
    public List<String> problems() {
        return List.copyOf(problems);
    }

    /** {@return le nombre de cellules engendrées} */
    public int size() {
        return entries.size();
    }

    /**
     * {@return si cette cellule a été engendrée}
     *
     * @param cell la cellule
     */
    public boolean contains(GalaxyCell cell) {
        return entries.containsKey(cell);
    }

    /**
     * {@return l'enregistrement de cette cellule}
     *
     * @param cell la cellule
     */
    public Optional<Entry> get(GalaxyCell cell) {
        return Optional.ofNullable(entries.get(cell));
    }

    /** {@return toutes les cellules engendrées, par indices croissants} */
    public List<Entry> all() {
        return List.copyOf(entries.values());
    }

    /**
     * Retient une cellule engendrée (une cellule déjà retenue est remplacée).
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
        Transaction write = new Transaction().put(key(cell), Wire.bytes(out -> encode(out, entry)));
        remember(cell);
        entries.put(cell, entry);
        store.commit(write);
    }

    /** Si le lot en cours est abandonné, cette cellule revient à ce qu'elle est maintenant. */
    private void remember(GalaxyCell cell) {
        Entry before = entries.get(cell);
        store.onRollback(() -> {
            if (before == null) {
                entries.remove(cell);
            } else {
                entries.put(cell, before);
            }
        });
    }

    private static Key key(GalaxyCell cell) {
        return new Key(TABLE, SHARD, cell.key());
    }

    private static void encode(DataOutputStream out, Entry entry) throws IOException {
        out.writeInt(FORMAT);
        Wire.id(out, entry.generator());
        out.writeInt(entry.version());
    }

    private static Entry decode(GalaxyCell cell, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown procedural cell format " + format);
        }
        return new Entry(cell, Wire.id(in), in.readInt());
    }
}
