package fr.eriniumgroup.space.core.regions;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * Les régions et leur sauvegarde, rangées par carrés du monde pour qu'une recherche à un bloc n'en regarde que
 * quelques-unes. Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé, ignoré et laissé tel
 * quel. Le droit de se chevaucher se décide ailleurs : il dépend des types.
 */
public final class RegionRegistry {
    private static final String TABLE = "regions";
    private static final int FORMAT = 1;
    /** Côté d'un carré de rangement, en puissance de deux. */
    private static final int SHIFT = 8;
    /** Au-delà, une boîte est examinée pour toute sa dimension plutôt que rangée carré par carré. */
    private static final long WIDE = 1024;

    private static final Comparator<RegionImpl> INNERMOST =
            Comparator.comparingDouble(RegionImpl::volume).thenComparing(RegionImpl::id);

    private static final class Dimension {
        final Map<Long, Set<UUID>> squares = new HashMap<>();
        final Set<UUID> wide = new LinkedHashSet<>();
    }

    private final Records store;
    private final ToIntFunction<Id> lawVersion;
    private final Map<UUID, RegionImpl> regions = new LinkedHashMap<>();
    private final Map<Id, Dimension> dimensions = new HashMap<>();
    private final List<Notice> problems = new ArrayList<>();
    private long revision;
    private Consumer<UUID> onChange = id -> {
    };

    /** @param lawVersion la version actuelle d'une loi de mouvement, pour les ancrages écrits */
    public RegionRegistry(Records store, ToIntFunction<Id> lawVersion) {
        this.store = store;
        this.lawVersion = lawVersion;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                try {
                    index(Wire.read(bytes, in -> decode(UUID.fromString(id), in)));
                } catch (IOException | RuntimeException e) {
                    problems.add(Notice.of("data.region", "region %1$s is unreadable and ignored: %2$s", id,
                            e.getMessage()));
                }
            });
        }
    }

    /**
     * À qui dire qu'une région vient d'être créée, changée ou retirée, lot abandonné compris. Il ne fait que le noter : le
     * registre est au milieu de son travail.
     */
    public void onChange(Consumer<UUID> listener) {
        onChange = Objects.requireNonNull(listener, "listener");
    }

    /** {@return combien d'enregistrements restent sur le disque sans qu'on sache les lire : ce qu'ils disent manque ici} */
    public int unreadable() {
        return problems.size();
    }

    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    /** Augmente à chaque changement : qui l'affiche sait quand se rafraîchir. */
    public long revision() {
        return revision;
    }

    public Optional<RegionImpl> get(UUID id) {
        return Optional.ofNullable(regions.get(id));
    }

    public Collection<RegionImpl> all() {
        return List.copyOf(regions.values());
    }

    public List<RegionImpl> ownedBy(Owner owner) {
        return regions.values().stream().filter(region -> owner.equals(region.owner())).toList();
    }

    /** Les régions qui couvrent ce bloc, la plus intérieure d'abord. */
    public List<RegionImpl> at(Id dimension, int x, int y, int z) {
        Dimension index = dimensions.get(dimension);
        if (index == null) {
            return List.of();
        }
        List<RegionImpl> found = new ArrayList<>();
        for (Set<UUID> ids : List.of(index.squares.getOrDefault(square(x >> SHIFT, z >> SHIFT), Set.of()),
                index.wide)) {
            for (UUID id : ids) {
                RegionImpl region = regions.get(id);
                if (region.contains(x, y, z) && !found.contains(region)) {
                    found.add(region);
                }
            }
        }
        if (found.size() > 1) {
            found.sort(INNERMOST);
        }
        return found;
    }

    /** Les régions qui ont un bloc commun avec ces boîtes. */
    public List<RegionImpl> overlapping(Id dimension, List<Box> boxes) {
        Dimension index = dimensions.get(dimension);
        if (index == null) {
            return List.of();
        }
        Set<UUID> candidates = new LinkedHashSet<>(index.wide);
        for (Box box : boxes) {
            if (squares(box) > WIDE) {
                index.squares.values().forEach(candidates::addAll);
                break;
            }
            for (int x = box.minX() >> SHIFT; x <= box.maxX() >> SHIFT; x++) {
                for (int z = box.minZ() >> SHIFT; z <= box.maxZ() >> SHIFT; z++) {
                    candidates.addAll(index.squares.getOrDefault(square(x, z), Set.of()));
                }
            }
        }
        return candidates.stream().map(regions::get).filter(region -> region.intersects(dimension, boxes)).toList();
    }

    /** Lève {@code LIMIT_REACHED} si ce propriétaire ne peut pas en avoir une de plus ; limite négative : aucune. */
    public void checkRoom(Owner owner, int limit) {
        if (owner != null && limit >= 0 && ownedBy(owner).size() >= limit) {
            throw new Refused(Refused.Reason.LIMIT_REACHED, "this owner already has " + limit + " regions");
        }
    }

    public RegionImpl add(RegionImpl region, int limit) {
        if (regions.containsKey(region.id())) {
            throw new IllegalArgumentException("region " + region.id() + " already exists");
        }
        checkRoom(region.owner(), limit);
        return write(region);
    }

    public RegionImpl update(RegionImpl region) {
        if (!regions.containsKey(region.id())) {
            throw new IllegalArgumentException("no region " + region.id());
        }
        return write(region);
    }

    public void remove(UUID id) {
        remember(id);
        RegionImpl region = regions.remove(id);
        if (region != null) {
            unindex(region);
            revision++;
            store.commit(new Transaction().remove(key(id)));
            onChange.accept(id);
        }
    }

    /** Celles dont la durée est écoulée à cet instant. Les régions sont peu nombreuses : elles sont parcourues. */
    public List<RegionImpl> due(double time) {
        return regions.values().stream().filter(region -> region.expiresAt() <= time).toList();
    }

    private RegionImpl write(RegionImpl region) {
        byte[] bytes = Wire.bytes(out -> encode(out, region));
        RegionImpl previous = regions.get(region.id());
        if (previous != null) {
            unindex(previous);
        }
        remember(region.id());
        index(region);
        store.commit(new Transaction().put(key(region.id()), bytes));
        onChange.accept(region.id());
        return region;
    }

    /** Si le lot en cours est abandonné, cette région revient à ce qu'elle est maintenant, rangement compris. */
    private void remember(UUID id) {
        RegionImpl before = regions.get(id);
        store.onRollback(() -> {
            RegionImpl now = regions.remove(id);
            if (now != null) {
                unindex(now);
            }
            if (before != null) {
                index(before);
            }
            revision++;
            onChange.accept(id);
        });
    }

    private void index(RegionImpl region) {
        regions.put(region.id(), region);
        Dimension index = dimensions.computeIfAbsent(region.dimension(), ignored -> new Dimension());
        for (Box box : region.boxes()) {
            if (squares(box) > WIDE) {
                index.wide.add(region.id());
                continue;
            }
            for (int x = box.minX() >> SHIFT; x <= box.maxX() >> SHIFT; x++) {
                for (int z = box.minZ() >> SHIFT; z <= box.maxZ() >> SHIFT; z++) {
                    index.squares.computeIfAbsent(square(x, z), ignored -> new LinkedHashSet<>()).add(region.id());
                }
            }
        }
        revision++;
    }

    private void unindex(RegionImpl region) {
        Dimension index = dimensions.get(region.dimension());
        index.wide.remove(region.id());
        index.squares.values().removeIf(ids -> {
            ids.remove(region.id());
            return ids.isEmpty();
        });
    }

    private static long squares(Box box) {
        return ((long) (box.maxX() >> SHIFT) - (box.minX() >> SHIFT) + 1)
                * ((long) (box.maxZ() >> SHIFT) - (box.minZ() >> SHIFT) + 1);
    }

    private static long square(int x, int z) {
        return (long) x << 32 | z & 0xffffffffL;
    }

    private static Key key(UUID id) {
        return new Key(TABLE, id.toString().substring(0, 1), id.toString());
    }

    private void encode(DataOutputStream out, RegionImpl region) throws IOException {
        out.writeInt(FORMAT);
        Wire.id(out, region.type());
        Wire.id(out, region.dimension());
        out.writeInt(region.boxes().size());
        for (Box box : region.boxes()) {
            Wire.box(out, box);
        }
        Wire.owner(out, region.owner());
        Wire.label(out, region.name());
        out.writeBoolean(region.anchor() != null);
        if (region.anchor() != null) {
            Wire.anchor(out, region.anchor(), lawVersion);
        }
        Wire.data(out, region.data());
        out.writeDouble(region.expiresAt());
        out.writeBoolean(region.cells() != null);
        if (region.cells() != null) {
            Cells cells = region.cells();
            Wire.id(out, cells.space());
            out.writeInt(cells.x());
            out.writeInt(cells.z());
            out.writeInt(cells.width());
            out.writeInt(cells.depth());
        }
    }

    private RegionImpl decode(UUID id, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown region format " + format);
        }
        Id type = Wire.id(in);
        Id dimension = Wire.id(in);
        int count = in.readInt();
        if (count < 1 || count > in.available()) {
            throw new IOException("invalid box count " + count);
        }
        List<Box> boxes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            boxes.add(Wire.box(in));
        }
        return new RegionImpl(id, type, dimension, boxes, Wire.owner(in), Wire.label(in),
                in.readBoolean() ? Wire.anchor(in) : null, Wire.data(in), in.readDouble(),
                in.readBoolean() ? new Cells(Wire.id(in), in.readInt(), in.readInt(), in.readInt(), in.readInt())
                        : null);
    }
}
