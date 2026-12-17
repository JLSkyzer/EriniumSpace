package fr.eriniumgroup.space.core.regions;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * La géométrie des espaces, figée dans le monde à leur premier usage, les parcelles libres, et celles qu'une région a
 * rendues et qui attendent d'être effacées avant de resservir.
 */
public final class CellAllocator {
    private static final String SPACES = "cell_spaces";
    private static final String FREED = "cell_erasures";
    /** Plus loin du centre, l'espace est tenu pour plein. */
    private static final int MAX_RING = 256;

    private final Records store;
    private final Map<Id, CellSpace> frozen = new HashMap<>();
    private final Map<UUID, Cells> freed = new LinkedHashMap<>();
    private final List<String> problems = new ArrayList<>();

    public CellAllocator(Records store) {
        this.store = store;
        for (String shard : store.shards(SPACES)) {
            store.readShard(SPACES, shard).forEach((id, bytes) -> {
                try {
                    frozen.put(Id.parse(id), Wire.read(bytes,
                            in -> new CellSpace(Wire.id(in), in.readInt(), in.readInt(), in.readInt())));
                } catch (IOException | RuntimeException e) {
                    problems.add("cell space " + id + " is unreadable: " + e.getMessage());
                }
            });
        }
        for (String shard : store.shards(FREED)) {
            store.readShard(FREED, shard).forEach((id, bytes) -> {
                try {
                    freed.put(UUID.fromString(id), Wire.read(bytes, in -> new Cells(Wire.id(in), in.readInt(),
                            in.readInt(), in.readInt(), in.readInt())));
                } catch (IOException | RuntimeException e) {
                    problems.add("freed cells " + id + " are unreadable and stay unused: " + e.getMessage());
                }
            });
        }
    }

    public List<String> problems() {
        return List.copyOf(problems);
    }

    /** La géométrie figée de cet espace, s'il a déjà servi. */
    public Optional<CellSpace> frozen(Id space) {
        return Optional.ofNullable(frozen.get(space));
    }

    /** Fige la géométrie de cet espace, ou rend celle qui l'est déjà. */
    public CellSpace freeze(Id space, CellSpace declared) {
        CellSpace known = frozen.get(space);
        if (known != null) {
            return known;
        }
        store.onRollback(() -> frozen.remove(space));
        frozen.put(space, declared);
        store.commit(new Transaction().put(new Key(SPACES, "all", space.toString()), Wire.bytes(out -> {
            Wire.id(out, declared.dimension());
            out.writeInt(declared.spacing());
            out.writeInt(declared.size());
            out.writeInt(declared.floorY());
        })));
        return declared;
    }

    /**
     * Le premier rectangle libre en partant du centre. Rien n'est réservé : la région qui le prend le fait en
     * s'enregistrant.
     *
     * @param taken vrai si ce rectangle touche quelque chose de vivant ; les effacements en attente sont comptés ici
     * @throws Refused {@code OVERLAP} quand l'espace n'a plus de place
     */
    public Cells find(Id space, int width, int depth, Predicate<Cells> taken) {
        for (int ring = 0; ring <= MAX_RING; ring++) {
            for (int x = -ring; x <= ring; x++) {
                // Le pourtour de l'anneau seulement.
                int step = Math.abs(x) == ring ? 1 : 2 * ring;
                for (int z = -ring; z <= ring; z += Math.max(1, step)) {
                    Cells cells = new Cells(space, x, z, width, depth);
                    if (!pending(cells) && !taken.test(cells)) {
                        return cells;
                    }
                }
            }
        }
        throw new Refused(Refused.Reason.OVERLAP, "no room left in space " + space);
    }

    /** Vrai si une de ces parcelles attend encore d'être effacée. */
    public boolean pending(Cells cells) {
        return freed.values().stream().anyMatch(other -> other.space().equals(cells.space())
                && cells.x() < other.x() + other.width() && other.x() < cells.x() + cells.width()
                && cells.z() < other.z() + other.depth() && other.z() < cells.z() + cells.depth());
    }

    /** Une région a disparu : ses parcelles attendent leur effacement. */
    public void release(UUID region, Cells cells) {
        remember(region);
        freed.put(region, cells);
        store.commit(new Transaction().put(key(region), Wire.bytes(out -> {
            Wire.id(out, cells.space());
            out.writeInt(cells.x());
            out.writeInt(cells.z());
            out.writeInt(cells.width());
            out.writeInt(cells.depth());
        })));
    }

    /** Ce qu'il reste à effacer, les plus anciennes d'abord. */
    public Map<UUID, Cells> toErase() {
        return new LinkedHashMap<>(freed);
    }

    /** Effacées : elles resservent. */
    public void erased(UUID region) {
        remember(region);
        if (freed.remove(region) != null) {
            store.commit(new Transaction().remove(key(region)));
        }
    }

    /** Si le lot en cours est abandonné, ces parcelles reviennent à leur attente d'avant, ou à aucune. */
    private void remember(UUID region) {
        Cells before = freed.get(region);
        store.onRollback(() -> {
            if (before == null) {
                freed.remove(region);
            } else {
                freed.put(region, before);
            }
        });
    }

    private static Key key(UUID region) {
        return new Key(FREED, "all", region.toString());
    }
}
