package fr.eriniumgroup.space.core.zones;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.Owner;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Les zones créées en jeu, les changements faits en jeu aux zones des data packs, et leur sauvegarde. Un enregistrement illisible, ou écrit par un moteur plus récent, est
 * signalé, ignoré et laissé tel quel ; une zone dont le type est absent est gardée et signalée.
 */
public final class ZoneRegistry {
    private static final String TABLE = "zones";
    /** 2 : la priorité ; 1 se relit avec 0. */
    private static final int FORMAT = 2;
    private static final String CHANGES = "zone_changes";
    private static final int CHANGE_FORMAT = 1;

    /**
     * Ce que le jeu a fait d'une zone de data pack : {@code zone} est sa version changée, {@code null} si elle a été
     * retirée.
     */
    public record Change(ZoneRecord zone) {
    }

    private final Records store;
    private final ToIntFunction<Id> lawVersion;
    private final Predicate<Id> known;
    private final Map<UUID, ZoneRecord> zones = new LinkedHashMap<>();
    private final Map<UUID, Change> changes = new LinkedHashMap<>();
    /** Les changements illisibles : jamais écrasés. */
    private final Set<UUID> locked = new HashSet<>();
    private final List<Notice> unreadable = new ArrayList<>();
    private long revision;
    private Consumer<UUID> onChange = id -> {
    };

    /**
     * @param lawVersion la version actuelle d'une loi de mouvement, pour les ancrages écrits
     * @param known      si un type de zone est déclaré
     */
    public ZoneRegistry(Records store, ToIntFunction<Id> lawVersion, Predicate<Id> known) {
        this.store = store;
        this.lawVersion = lawVersion;
        this.known = known;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                try {
                    ZoneRecord zone = Wire.read(bytes, in -> decode(UUID.fromString(id), in));
                    zones.put(zone.id(), zone);
                } catch (IOException | RuntimeException e) {
                    unreadable.add(Notice.of("data.zone", "zone %1$s is unreadable and ignored: %2$s", id,
                            e.getMessage()));
                }
            });
        }
        for (String shard : store.shards(CHANGES)) {
            store.readShard(CHANGES, shard).forEach((id, bytes) -> {
                try {
                    UUID zone = UUID.fromString(id);
                    changes.put(zone, Wire.read(bytes, in -> {
                        int format = in.readInt();
                        if (format != CHANGE_FORMAT) {
                            throw new IOException("unknown format " + format);
                        }
                        return new Change(in.readBoolean() ? null : decode(zone, in));
                    }));
                } catch (IOException | RuntimeException e) {
                    unreadable.add(Notice.of("data.zone_change",
                            "change of the data pack zone %1$s is unreadable and left as it is: %2$s", id,
                            e.getMessage()));
                    try {
                        locked.add(UUID.fromString(id));
                    } catch (IllegalArgumentException ignored) {
                        // Pas un identifiant : aucune zone ne l'écrasera.
                    }
                }
            });
        }
    }

    /**
     * À qui dire qu'une zone vient d'être créée, changée ou retirée, celles des data packs et lot abandonné compris. Il
     * ne fait que le noter : le registre est au milieu de son travail.
     */
    public void onChange(Consumer<UUID> listener) {
        onChange = Objects.requireNonNull(listener, "listener");
    }

    /** {@return combien d'enregistrements restent sur le disque sans qu'on sache les lire : ce qu'ils disent manque ici} */
    public int unreadable() {
        return unreadable.size();
    }

    public List<Notice> problems() {
        List<Notice> problems = new ArrayList<>(unreadable);
        for (ZoneRecord zone : zones.values()) {
            if (!known.test(zone.type())) {
                problems.add(Notice.of("data.zone_type", "zone %1$s has the unknown type %2$s: kept without effect",
                        zone.id(), zone.type()));
            }
        }
        return problems;
    }

    /** Augmente à chaque changement : qui l'affiche sait quand se rafraîchir. */
    public long revision() {
        return revision;
    }

    public Optional<ZoneRecord> get(UUID id) {
        return Optional.ofNullable(zones.get(id));
    }

    public Collection<ZoneRecord> all() {
        return List.copyOf(zones.values());
    }

    /** {@return ce que le jeu a fait de cette zone de data pack, ou {@code null}} */
    public Change change(UUID id) {
        return changes.get(id);
    }

    /** {@return les changements faits à des zones de data pack} */
    public Map<UUID, Change> changes() {
        return Map.copyOf(changes);
    }

    /** La version d'une zone de data pack qui vaut désormais. Aucune limite ne la compte : elle n'ajoute rien. */
    public ZoneRecord override(ZoneRecord zone) {
        change(zone.id(), new Change(zone));
        return zone;
    }

    /** Une zone de data pack retirée. */
    public void hide(UUID id) {
        change(id, new Change(null));
    }

    /** La zone de data pack redevient celle de son fichier. */
    public void forget(UUID id) {
        if (!changes.containsKey(id)) {
            return;
        }
        rememberChange(id);
        changes.remove(id);
        revision++;
        onChange.accept(id);
        store.commit(new Transaction().remove(changeKey(id)));
    }

    private void change(UUID id, Change change) {
        if (locked.contains(id)) {
            throw new Refused(Refused.Reason.NOT_ALLOWED,
                    "the saved change of zone " + id + " is unreadable and left as it is");
        }
        byte[] bytes = Wire.bytes(out -> {
            out.writeInt(CHANGE_FORMAT);
            out.writeBoolean(change.zone() == null);
            if (change.zone() != null) {
                encode(out, change.zone());
            }
        });
        rememberChange(id);
        changes.put(id, change);
        revision++;
        onChange.accept(id);
        store.commit(new Transaction().put(changeKey(id), bytes));
    }

    private void rememberChange(UUID id) {
        Change before = changes.get(id);
        store.onRollback(() -> {
            if (before == null) {
                changes.remove(id);
            } else {
                changes.put(id, before);
            }
            revision++;
            onChange.accept(id);
        });
    }

    private static Key changeKey(UUID id) {
        return new Key(CHANGES, id.toString().substring(0, 1), id.toString());
    }

    /**
     * Ajoute une zone ; limite négative : aucune. {@code perOwner} ne compte que les zones d'un propriétaire.
     */
    public ZoneRecord add(ZoneRecord zone, int perOwner, int total) {
        if (zones.containsKey(zone.id())) {
            throw new IllegalArgumentException("zone " + zone.id() + " already exists");
        }
        if (total >= 0 && zones.size() >= total) {
            throw new Refused(Refused.Reason.LIMIT_REACHED, "there are already " + total + " zones");
        }
        Owner owner = zone.owner();
        if (owner != null && perOwner >= 0
                && zones.values().stream().filter(other -> owner.equals(other.owner())).count() >= perOwner) {
            throw new Refused(Refused.Reason.LIMIT_REACHED, "this owner already has " + perOwner + " zones");
        }
        return write(zone);
    }

    public ZoneRecord update(ZoneRecord zone) {
        if (!zones.containsKey(zone.id())) {
            throw new IllegalArgumentException("no zone " + zone.id());
        }
        return write(zone);
    }

    public void remove(UUID id) {
        if (!zones.containsKey(id)) {
            return;
        }
        remember(id);
        zones.remove(id);
        revision++;
        onChange.accept(id);
        store.commit(new Transaction().remove(key(id)));
    }

    private ZoneRecord write(ZoneRecord zone) {
        byte[] bytes = Wire.bytes(out -> encode(out, zone));
        remember(zone.id());
        zones.put(zone.id(), zone);
        revision++;
        onChange.accept(zone.id());
        store.commit(new Transaction().put(key(zone.id()), bytes));
        return zone;
    }

    /** Si le lot en cours est abandonné, cette zone revient à ce qu'elle est maintenant. */
    private void remember(UUID id) {
        ZoneRecord before = zones.get(id);
        store.onRollback(() -> {
            if (before == null) {
                zones.remove(id);
            } else {
                zones.put(id, before);
            }
            revision++;
            onChange.accept(id);
        });
    }

    private static Key key(UUID id) {
        return new Key(TABLE, id.toString().substring(0, 1), id.toString());
    }

    private void encode(DataOutputStream out, ZoneRecord zone) throws IOException {
        out.writeInt(FORMAT);
        Wire.id(out, zone.type());
        Wire.anchor(out, zone.anchor(), lawVersion);
        Wire.id(out, zone.shape());
        Wire.text(out, zone.shapeParams());
        out.writeInt(zone.shapeVersion());
        Wire.data(out, zone.data());
        Wire.owner(out, zone.owner());
        out.writeInt(zone.priority());
    }

    private static ZoneRecord decode(UUID id, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT && format != 1) {
            throw new IOException("unknown zone format " + format + (format > FORMAT ? ", written by a newer engine" : ""));
        }
        return new ZoneRecord(id, Wire.id(in), Wire.anchor(in), Wire.id(in), Wire.text(in), in.readInt(), Wire.data(in),
                Wire.owner(in), format == 1 ? 0 : in.readInt());
    }
}
