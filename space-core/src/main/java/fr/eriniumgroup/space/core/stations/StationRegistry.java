package fr.eriniumgroup.space.core.stations;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Toutes les stations du monde, tenues en mémoire et écrites à chaque changement. Une parcelle n'est jamais
 * réattribuée : les blocs d'une station supprimée y restent. Les refus sont des {@link IllegalArgumentException}
 * dont le message peut être montré au joueur.
 */
public final class StationRegistry {
    public static final int MAX_NAME = 32;
    private static final String TABLE = "stations";
    private static final int VERSION = 1;

    private final RecordStore store;
    private final Map<UUID, Station> stations = new LinkedHashMap<>();
    private final Map<Integer, Station> byParcel = new HashMap<>();
    private final List<String> problems = new ArrayList<>();
    private final ParcelAllocator parcels;
    private long revision;

    public StationRegistry(RecordStore store, ParcelAllocator parcels) {
        this.store = store;
        this.parcels = parcels;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                try {
                    Station station = decode(UUID.fromString(id), bytes);
                    index(station);
                    parcels.used(station.parcel());
                } catch (IOException | IllegalArgumentException e) {
                    problems.add("station " + id + " is unreadable and ignored: " + e.getMessage());
                }
            });
        }
    }

    /** Augmente à chaque changement : qui l'affiche sait quand se rafraîchir. */
    public long revision() {
        return revision;
    }

    public List<String> problems() {
        return List.copyOf(problems);
    }

    public Optional<Station> get(UUID id) {
        return Optional.ofNullable(stations.get(id));
    }

    public List<Station> all() {
        return List.copyOf(stations.values());
    }

    public Optional<Station> atParcel(int parcel) {
        return Optional.ofNullable(byParcel.get(parcel));
    }

    public List<Station> visibleTo(UUID player) {
        return stations.values().stream().filter(station -> station.mayVisit(player))
                .sorted(Comparator.comparing(Station::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    public Station create(UUID owner, String name, Anchor anchor, int maxPerPlayer) {
        if (stations.values().stream().filter(s -> s.owner().equals(owner)).count() >= maxPerPlayer) {
            throw new IllegalArgumentException("you already own " + maxPerPlayer + " stations");
        }
        String clean = checkName(owner, name, null);
        Transaction transaction = new Transaction();
        int parcel = parcels.reserve(transaction);
        Station station = new Station(UUID.randomUUID(), clean, owner, Set.of(), false, parcel, anchor);
        store.commit(transaction.put(key(station.id()), encode(station)));
        parcels.used(parcel);
        index(station);
        return station;
    }

    public Station rename(UUID id, String name) {
        return change(id, s -> new Station(id, checkName(s.owner(), name, id), s.owner(), s.members(), s.open(),
                s.parcel(), s.anchor()));
    }

    public Station invite(UUID id, UUID player) {
        return change(id, s -> {
            Set<UUID> members = new HashSet<>(s.members());
            if (!s.owner().equals(player)) {
                members.add(player);
            }
            return new Station(id, s.name(), s.owner(), members, s.open(), s.parcel(), s.anchor());
        });
    }

    public Station dismiss(UUID id, UUID player) {
        return change(id, s -> {
            Set<UUID> members = new HashSet<>(s.members());
            members.remove(player);
            return new Station(id, s.name(), s.owner(), members, s.open(), s.parcel(), s.anchor());
        });
    }

    public Station setOpen(UUID id, boolean open) {
        return change(id, s -> new Station(id, s.name(), s.owner(), s.members(), open, s.parcel(), s.anchor()));
    }

    public void delete(UUID id) {
        Station station = require(id);
        store.commit(new Transaction().remove(key(id)));
        stations.remove(id);
        byParcel.remove(station.parcel());
        revision++;
    }

    private Station require(UUID id) {
        Station station = stations.get(id);
        if (station == null) {
            throw new IllegalArgumentException("no such station");
        }
        return station;
    }

    private Station change(UUID id, UnaryOperator<Station> edit) {
        Station changed = edit.apply(require(id));
        store.commit(new Transaction().put(key(id), encode(changed)));
        index(changed);
        return changed;
    }

    private void index(Station station) {
        stations.put(station.id(), station);
        byParcel.put(station.parcel(), station);
        revision++;
    }

    private String checkName(UUID owner, String name, UUID self) {
        String clean = name.strip();
        if (clean.isEmpty() || clean.length() > MAX_NAME || clean.chars().anyMatch(c -> c < 32 || c == 127 || c == '§')) {
            throw new IllegalArgumentException("a station name has 1 to " + MAX_NAME + " visible characters");
        }
        if (stations.values().stream().anyMatch(s -> s.owner().equals(owner) && !s.id().equals(self)
                && s.name().equalsIgnoreCase(clean))) {
            throw new IllegalArgumentException("you already have a station named " + clean);
        }
        return clean;
    }

    private static Key key(UUID id) {
        return new Key(TABLE, id.toString().substring(0, 1), id.toString());
    }

    private static byte[] encode(Station station) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            out.writeUTF(station.name());
            write(out, station.owner());
            out.writeInt(station.members().size());
            for (UUID member : station.members()) {
                write(out, member);
            }
            out.writeBoolean(station.open());
            out.writeInt(station.parcel());
            out.writeUTF(station.anchor().body().toString());
            OrbitElements o = station.anchor().orbit();
            for (double value : new double[] {o.semiMajorAxis(), o.eccentricity(), o.inclination(),
                    o.ascendingNode(), o.argumentOfPeriapsis(), o.meanAnomalyAtEpoch(), o.period()}) {
                out.writeDouble(value);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static Station decode(UUID id, byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        int version = in.readByte();
        if (version != VERSION) {
            throw new IOException("unknown station format " + version);
        }
        String name = in.readUTF();
        UUID owner = readUuid(in);
        int count = in.readInt();
        Set<UUID> members = new HashSet<>();
        for (int i = 0; i < count; i++) {
            members.add(readUuid(in));
        }
        boolean open = in.readBoolean();
        int parcel = in.readInt();
        Id body = Id.parse(in.readUTF());
        OrbitElements orbit = new OrbitElements(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(),
                in.readDouble(), in.readDouble(), in.readDouble());
        return new Station(id, name, owner, members, open, parcel, new Anchor(body, orbit));
    }

    private static void write(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }
}
