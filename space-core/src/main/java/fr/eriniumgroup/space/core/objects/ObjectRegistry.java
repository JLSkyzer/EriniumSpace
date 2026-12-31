package fr.eriniumgroup.space.core.objects;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * Les objets libres et leur sauvegarde. Il ne sait pas où ils sont : l'index de l'espace, prévenu par
 * {@link #onChange}, les cherche avec tout le reste.
 *
 * <p>Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé, ignoré et laissé tel quel.
 */
public final class ObjectRegistry {
    private static final String TABLE = "objects";
    /** Le format 2 ajoute le secteur d'où vient l'objet ; le 1 se lit toujours. */
    private static final int FORMAT = 2;

    private final Records store;
    private final ToIntFunction<Id> lawVersion;
    private final Map<UUID, FreeObject> objects = new LinkedHashMap<>();
    private final NavigableMap<Double, Set<UUID>> expiries = new TreeMap<>();
    /** Par secteur, ceux qu'un remplisseur y a mis, où qu'ils soient allés depuis. */
    private final Map<SectorKey, Set<UUID>> bySector = new HashMap<>();
    /** Par objet, ceux qui sont accrochés à lui. */
    private final Map<Ref, Set<UUID>> carried = new HashMap<>();
    private final List<Notice> problems = new ArrayList<>();
    private Consumer<UUID> onChange = id -> {
    };

    /** @param lawVersion la version actuelle d'une loi de mouvement, négative si elle est inconnue */
    public ObjectRegistry(Records store, ToIntFunction<Id> lawVersion) {
        this.store = store;
        this.lawVersion = lawVersion;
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

    /** {@return combien d'enregistrements restent sur le disque sans qu'on sache les lire : ce qu'ils disent manque ici} */
    public int unreadable() {
        return problems.size();
    }

    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    /**
     * À qui dire qu'un objet vient d'être créé, changé ou retiré, lot abandonné compris. Il ne fait que le noter : le
     * registre est au milieu de son travail.
     */
    public void onChange(Consumer<UUID> listener) {
        onChange = Objects.requireNonNull(listener, "listener");
    }

    public boolean isEmpty() {
        return objects.isEmpty();
    }

    public Optional<FreeObject> get(UUID id) {
        return Optional.ofNullable(objects.get(id));
    }

    public Collection<FreeObject> all() {
        return List.copyOf(objects.values());
    }

    /** Ce qu'un remplisseur a mis dans ce secteur et qui existe encore, où que ce soit maintenant. */
    public List<FreeObject> madeIn(SectorKey sector) {
        return bySector.getOrDefault(sector, Set.of()).stream().map(objects::get).toList();
    }

    /** {@return les objets accrochés à cet objet, une copie} */
    public Set<UUID> carriedBy(Ref object) {
        return Set.copyOf(carried.getOrDefault(object, Set.of()));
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
            onChange.accept(id);
        }
    }

    /** Ceux dont la durée est écoulée à cet instant, les plus anciens d'abord. */
    public List<FreeObject> due(double time) {
        List<FreeObject> due = new ArrayList<>();
        expiries.headMap(time, true).values().forEach(ids -> ids.forEach(id -> due.add(objects.get(id))));
        return due;
    }

    private FreeObject write(FreeObject object) {
        // Encodé d'abord : ce qui ne s'écrit pas ne change rien.
        byte[] bytes = Wire.bytes(out -> encode(out, object));
        FreeObject previous = objects.get(object.id());
        if (previous != null) {
            unindex(previous);
        }
        // L'état d'avant : l'objet n'est plus dans les échéances, mais il est encore connu.
        remember(object.id());
        index(object);
        store.commit(new Transaction().put(key(object.id()), bytes));
        onChange.accept(object.id());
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
            onChange.accept(id);
        });
    }

    private void index(FreeObject object) {
        objects.put(object.id(), object);
        if (object.expiresAt() != Double.POSITIVE_INFINITY) {
            expiries.computeIfAbsent(object.expiresAt(), ignored -> new LinkedHashSet<>()).add(object.id());
        }
        if (object.origin() != null) {
            bySector.computeIfAbsent(object.origin().sector(), ignored -> new LinkedHashSet<>()).add(object.id());
        }
        Ref around = object.anchor().around();
        if (around.kind().equals(Ref.OBJECT)) {
            carried.computeIfAbsent(around, ignored -> new HashSet<>()).add(object.id());
        }
    }

    private void unindex(FreeObject object) {
        Set<UUID> ending = expiries.get(object.expiresAt());
        if (ending != null) {
            ending.remove(object.id());
            if (ending.isEmpty()) {
                expiries.remove(object.expiresAt());
            }
        }
        if (object.origin() != null) {
            Set<UUID> made = bySector.get(object.origin().sector());
            made.remove(object.id());
            if (made.isEmpty()) {
                bySector.remove(object.origin().sector());
            }
        }
        Set<UUID> hanging = carried.get(object.anchor().around());
        if (hanging != null) {
            hanging.remove(object.id());
            if (hanging.isEmpty()) {
                carried.remove(object.anchor().around());
            }
        }
    }

    private static Key key(UUID id) {
        return new Key(TABLE, id.toString().substring(0, 1), id.toString());
    }

    private void encode(DataOutputStream out, FreeObject object) throws IOException {
        out.writeInt(FORMAT);
        Wire.id(out, object.type());
        Wire.anchor(out, object.anchor(), lawVersion);
        Wire.owner(out, object.owner());
        Wire.data(out, object.data());
        out.writeDouble(object.expiresAt());
        FreeObject.Origin origin = object.origin();
        out.writeBoolean(origin != null);
        if (origin != null) {
            Wire.id(out, origin.sector().frame().kind());
            Wire.text(out, origin.sector().frame().key());
            out.writeLong(origin.sector().x());
            out.writeLong(origin.sector().y());
            out.writeLong(origin.sector().z());
            Wire.id(out, origin.filler());
        }
    }

    private FreeObject decode(UUID id, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format < 1 || format > FORMAT) {
            throw new IOException("unknown object format " + format);
        }
        return new FreeObject(id, Wire.id(in), Wire.anchor(in), Wire.owner(in), Wire.data(in), in.readDouble(),
                format > 1 && in.readBoolean() ? origin(in) : null);
    }

    private static FreeObject.Origin origin(DataInputStream in) throws IOException {
        Ref frame = new Ref(Wire.id(in), Wire.text(in));
        return new FreeObject.Origin(new SectorKey(frame, in.readLong(), in.readLong(), in.readLong()), Wire.id(in));
    }
}
