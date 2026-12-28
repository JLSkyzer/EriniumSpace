package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Rows;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Records;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Les événements qu'une fin a entraînés et qui attendent leur heure. Bornée ; sauvegardée. */
public final class ChainQueue {

    /**
     * Un événement attendu.
     *
     * @param due   l'heure d'univers à partir de laquelle il part
     * @param depth son rang dans l'enchaînement
     */
    public record Link(UUID id, Id type, double due, int depth) {
    }

    private final Rows<Link> rows;

    public ChainQueue(Records store) {
        this.rows = new Rows<>(store, "event_chains", 1, new Rows.Codec<>() {
            @Override
            public void write(DataOutputStream out, Link link) throws IOException {
                Wire.id(out, link.type());
                out.writeDouble(link.due());
                out.writeInt(link.depth());
            }

            @Override
            public Link read(String key, DataInputStream in) throws IOException {
                return new Link(UUID.fromString(key), Wire.id(in), in.readDouble(), in.readInt());
            }
        });
    }

    public List<String> problems() {
        return rows.problems();
    }

    /** {@return faux si la file est pleine : rien n'est ajouté} {@code max} à zéro ou moins : sans limite. */
    public boolean add(Id type, double due, int depth, int max) {
        if (max > 0 && rows.size() >= max) {
            return false;
        }
        Link link = new Link(UUID.randomUUID(), type, due, depth);
        return rows.put(link.id().toString(), link);
    }

    /** Ce dont l'heure est venue, du plus ancien au plus récent. */
    public List<Link> due(double now) {
        return rows.values().stream().filter(link -> link.due() <= now)
                .sorted(Comparator.comparingDouble(Link::due).thenComparing(Link::id)).toList();
    }

    public List<Link> all() {
        return rows.values();
    }

    public void remove(UUID id) {
        rows.remove(id.toString());
    }
}
