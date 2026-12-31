package fr.eriniumgroup.space.core.objects;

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
import java.util.Collection;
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
    private static final int FORMAT = 1;

    private final Records store;
    private final ToIntFunction<Id> lawVersion;
    private final Map<UUID, FreeObject> objects = new LinkedHashMap<>();
    private final NavigableMap<Double, Set<UUID>> expiries = new TreeMap<>();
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
    }

    private void unindex(FreeObject object) {
        Set<UUID> ending = expiries.get(object.expiresAt());
        if (ending != null) {
            ending.remove(object.id());
            if (ending.isEmpty()) {
                expiries.remove(object.expiresAt());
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
    }

    private FreeObject decode(UUID id, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown object format " + format);
        }
        return new FreeObject(id, Wire.id(in), Wire.anchor(in), Wire.owner(in), Wire.data(in), in.readDouble());
    }
}
