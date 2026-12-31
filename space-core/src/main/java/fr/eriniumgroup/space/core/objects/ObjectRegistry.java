package fr.eriniumgroup.space.core.objects;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Les objets libres et leur sauvegarde, avec de quoi chercher sans les parcourir tous : ceux qui sont posés à un point
 * fixe d'un système sont rangés par secteur ; les autres par ce autour de quoi ils sont placés, écartés d'un bloc quand
 * ce repère est trop loin pour qu'aucun n'atteigne la recherche.
 *
 * <p>Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé, ignoré et laissé tel quel.
 */
public final class ObjectRegistry {
    private static final String TABLE = "objects";
    private static final int FORMAT = 1;

    /** Ce que le registre demande aux types déclarés. */
    public interface Rules {
        /** La version actuelle d'une loi de mouvement, négative si elle est inconnue. */
        int motionVersion(Id law);

        /** Le rayon de cet objet, zéro pour un point ou un type inconnu. */
        double radius(FreeObject object);
    }

    private record Cell(long x, long y, long z) {
    }

    /** Les objets immobiles d'un système. */
    private static final class Grid {
        final Map<Cell, Set<UUID>> cells = new HashMap<>();
        /** Le plus grand rayon jamais rangé ici : ne fait qu'élargir la recherche. */
        double widest;
    }

    /** Les objets qui suivent un même repère. */
    private static final class Group {
        final Map<UUID, Double> reach = new LinkedHashMap<>();
        /** Le plus loin du repère qu'un membre puisse toucher ; NaN quand il est à recompter. */
        double furthest = 0;

        double furthest() {
            if (Double.isNaN(furthest)) {
                furthest = reach.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
            }
            return furthest;
        }
    }

    /** Où un objet est rangé, pour l'en retirer. */
    private record Place(Id system, Cell cell, Ref around, double radius) {
    }

    private final Records store;
    private final double cellSize;
    private final Rules rules;
    private final Map<UUID, FreeObject> objects = new LinkedHashMap<>();
    private final Map<UUID, Place> places = new HashMap<>();
    private final Map<Id, Grid> grids = new HashMap<>();
    private final Map<Ref, Group> groups = new HashMap<>();
    private final NavigableMap<Double, Set<UUID>> expiries = new TreeMap<>();
    private final List<Notice> problems = new ArrayList<>();

    public ObjectRegistry(Records store, double cellSize, Rules rules) {
        if (!(cellSize > 0)) {
            throw new IllegalArgumentException("the sector size must be positive");
        }
        this.store = store;
        this.cellSize = cellSize;
        this.rules = rules;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                try {
                    index(Wire.read(bytes, in -> decode(UUID.fromString(id), in)));
                } catch (IOException | RuntimeException e) {
                    problems.add(Notice.of("data.object", "object %1$s is unreadable and ignored: %2$s", id,
                            e.getMessage()));
                }
            });
        }
    }

    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    public Optional<FreeObject> get(UUID id) {
        return Optional.ofNullable(objects.get(id));
    }

    public Collection<FreeObject> all() {
        return List.copyOf(objects.values());
    }

    public FreeObject add(FreeObject object) {
        if (objects.containsKey(object.id())) {
            throw new IllegalArgumentException("object " + object.id() + " already exists");
        }
        return write(object);
    }

    public FreeObject update(FreeObject object) {
        if (!objects.containsKey(object.id())) {
            throw new IllegalArgumentException("no object " + object.id());
        }
        return write(object);
    }

    public void remove(UUID id) {
        remember(id);
        FreeObject object = objects.remove(id);
        if (object != null) {
            unindex(object);
            store.commit(new Transaction().remove(key(id)));
        }
    }

    /** Ceux dont la durée est écoulée à cet instant, les plus anciens d'abord. */
    public List<FreeObject> due(double time) {
        List<FreeObject> due = new ArrayList<>();
        expiries.headMap(time, true).values().forEach(ids -> ids.forEach(id -> due.add(objects.get(id))));
        return due;
    }

    /**
     * Les objets à moins de {@code radius} mètres du centre, leur propre rayon compté.
     *
     * @param frames    la pose d'un repère, maintenant
     * @param positions la pose d'un objet placé ainsi, maintenant
     */
    public List<FreeObject> within(SpacePos centre, double radius, Predicate<Id> types,
            Function<Ref, Optional<Pose>> frames, Function<Anchor, Optional<Pose>> positions) {
        if (!(radius >= 0)) {
            throw new IllegalArgumentException("a radius cannot be negative");
        }
        List<FreeObject> found = new ArrayList<>();
        Grid grid = grids.get(centre.system());
        if (grid != null) {
            Vec3d local = centre.relativeTo(SpacePos.origin(centre.system()));
            for (UUID id : candidates(grid, local, radius + grid.widest)) {
                keep(objects.get(id), centre, radius, types, positions, found);
            }
        }
        groups.forEach((around, group) -> {
            Pose frame = frames.apply(around).orElse(null);
            if (frame == null || !frame.position().system().equals(centre.system())
                    || frame.position().distanceTo(centre) > radius + group.furthest()) {
                return;
            }
            group.reach.keySet().forEach(id -> keep(objects.get(id), centre, radius, types, positions, found));
        });
        return found;
    }

    private void keep(FreeObject object, SpacePos centre, double radius, Predicate<Id> types,
            Function<Anchor, Optional<Pose>> positions, List<FreeObject> found) {
        if (!types.test(object.type())) {
            return;
        }
        Pose pose = positions.apply(object.anchor()).orElse(null);
        if (pose != null && pose.position().system().equals(centre.system())
                && pose.position().distanceTo(centre) <= radius + places.get(object.id()).radius()) {
            found.add(object);
        }
    }

    private Collection<UUID> candidates(Grid grid, Vec3d local, double reach) {
        Cell low = cell(new Vec3d(local.x() - reach, local.y() - reach, local.z() - reach));
        Cell high = cell(new Vec3d(local.x() + reach, local.y() + reach, local.z() + reach));
        // Compté en double : un rayon immense ou infini déborde un long, et paraîtrait ne couvrir aucun secteur.
        double volume = span(low.x(), high.x()) * span(low.y(), high.y()) * span(low.z(), high.z());
        List<UUID> ids = new ArrayList<>();
        if (volume <= grid.cells.size()) {
            for (long x = low.x(); x <= high.x(); x++) {
                for (long y = low.y(); y <= high.y(); y++) {
                    for (long z = low.z(); z <= high.z(); z++) {
                        ids.addAll(grid.cells.getOrDefault(new Cell(x, y, z), Set.of()));
                    }
                }
            }
        } else {
            grid.cells.forEach((cell, inside) -> {
                if (cell.x() >= low.x() && cell.x() <= high.x() && cell.y() >= low.y() && cell.y() <= high.y()
                        && cell.z() >= low.z() && cell.z() <= high.z()) {
                    ids.addAll(inside);
                }
            });
        }
        return ids;
    }

    private static double span(long low, long high) {
        return (double) high - low + 1;
    }

    private Cell cell(Vec3d local) {
        return new Cell((long) Math.floor(local.x() / cellSize), (long) Math.floor(local.y() / cellSize),
                (long) Math.floor(local.z() / cellSize));
    }

    private FreeObject write(FreeObject object) {
        // Indexé d'abord : ce qui ne se range pas n'est pas écrit.
        byte[] bytes = Wire.bytes(out -> encode(out, object));
        FreeObject previous = objects.get(object.id());
        if (previous != null) {
            unindex(previous);
        }
        // L'état d'avant : l'objet n'est plus rangé, mais il est encore connu.
        remember(object.id());
        index(object);
        store.commit(new Transaction().put(key(object.id()), bytes));
        return object;
    }

    /** Si le lot en cours est abandonné, cet objet revient à ce qu'il est maintenant, rangement compris. */
    private void remember(UUID id) {
        FreeObject before = objects.get(id);
        store.onRollback(() -> {
            FreeObject now = objects.remove(id);
            if (now != null) {
                unindex(now);
            }
            if (before != null) {
                index(before);
            }
        });
    }

    private void index(FreeObject object) {
        UUID id = object.id();
        double radius = Math.max(0, rules.radius(object));
        Anchor anchor = object.anchor();
        Vec3d fixed = fixedOffset(anchor.motion());
        Place place;
        if (fixed != null && anchor.around().kind().equals(Ref.SYSTEM)) {
            Id system = Id.parse(anchor.around().key());
            Cell cell = cell(fixed);
            Grid grid = grids.computeIfAbsent(system, ignored -> new Grid());
            grid.cells.computeIfAbsent(cell, ignored -> new LinkedHashSet<>()).add(id);
            grid.widest = Math.max(grid.widest, radius);
            place = new Place(system, cell, null, radius);
        } else {
            double reach = bound(anchor.motion()) + radius;
            Group group = groups.computeIfAbsent(anchor.around(), ignored -> new Group());
            group.reach.put(id, reach);
            group.furthest = Math.max(group.furthest(), reach);
            place = new Place(null, null, anchor.around(), radius);
        }
        objects.put(id, object);
        places.put(id, place);
        if (object.expiresAt() != Double.POSITIVE_INFINITY) {
            expiries.computeIfAbsent(object.expiresAt(), ignored -> new LinkedHashSet<>()).add(id);
        }
    }

    private void unindex(FreeObject object) {
        Place place = places.remove(object.id());
        if (place.around() == null) {
            Grid grid = grids.get(place.system());
            Set<UUID> inside = grid.cells.get(place.cell());
            inside.remove(object.id());
            if (inside.isEmpty()) {
                grid.cells.remove(place.cell());
            }
        } else {
            Group group = groups.get(place.around());
            group.reach.remove(object.id());
            group.furthest = Double.NaN;
            if (group.reach.isEmpty()) {
                groups.remove(place.around());
            }
        }
        Set<UUID> ending = expiries.get(object.expiresAt());
        if (ending != null) {
            ending.remove(object.id());
            if (ending.isEmpty()) {
                expiries.remove(object.expiresAt());
            }
        }
    }

    /** Le décalage d'un mouvement fixe, ou {@code null} si ce n'en est pas un que le moteur sait lire. */
    private Vec3d fixedOffset(Motion motion) {
        if (!motion.type().equals(Motion.FIXED) || !current(motion)) {
            return null;
        }
        JsonObject params = JsonParser.parseString(motion.params()).getAsJsonObject();
        return new Vec3d(number(params, "x"), number(params, "y"), number(params, "z"));
    }

    /** La plus grande distance au repère que ce mouvement atteint ; l'infini quand le moteur ne sait pas la dire. */
    private double bound(Motion motion) {
        Vec3d fixed = fixedOffset(motion);
        if (fixed != null) {
            return fixed.length();
        }
        if (motion.type().equals(Motion.KEPLER) && current(motion)) {
            JsonObject params = JsonParser.parseString(motion.params()).getAsJsonObject();
            return number(params, "semi_major_axis") * (1 + number(params, "eccentricity"));
        }
        return Double.POSITIVE_INFINITY;
    }

    private boolean current(Motion motion) {
        return motion.version() == Motion.CURRENT || motion.version() == rules.motionVersion(motion.type());
    }

    private static double number(JsonObject params, String name) {
        return params.has(name) ? params.get(name).getAsDouble() : 0;
    }

    private static Key key(UUID id) {
        return new Key(TABLE, id.toString().substring(0, 1), id.toString());
    }

    private void encode(DataOutputStream out, FreeObject object) throws IOException {
        out.writeInt(FORMAT);
        Wire.id(out, object.type());
        Wire.anchor(out, object.anchor(), rules::motionVersion);
        Wire.owner(out, object.owner());
        Wire.data(out, object.data());
        out.writeDouble(object.expiresAt());
    }

    private FreeObject decode(UUID id, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown object format " + format);
        }
        return new FreeObject(id, Wire.id(in), Wire.anchor(in), Wire.owner(in), Wire.data(in), in.readDouble());
    }
}
