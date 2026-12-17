package fr.eriniumgroup.space.core.legacy.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.stations.ParcelAllocator;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Les vaisseaux du monde, un par joueur. Un trajet n'est écrit qu'au départ et à l'arrivée : entre les deux sa
 * position se calcule, il continue donc sans joueur et après un redémarrage.
 */
public final class VesselRegistry {
    private static final String TABLE = "vessels";
    private static final String PADS = "return_pads";
    private static final int VERSION = 1;

    /** Le pas de tir d'où un joueur est parti d'un astre, pour l'y ramener. */
    public record Pad(Id dimension, int x, int y, int z) {
    }

    private final RecordStore store;
    private final ParcelAllocator parcels;
    private final Map<UUID, Vessel> vessels = new LinkedHashMap<>();
    private final Map<UUID, Vessel> byOwner = new HashMap<>();
    private final Map<Integer, Vessel> byParcel = new HashMap<>();
    private final List<String> problems = new ArrayList<>();

    public VesselRegistry(RecordStore store, ParcelAllocator parcels) {
        this.store = store;
        this.parcels = parcels;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                try {
                    Vessel vessel = decode(UUID.fromString(id), bytes);
                    index(vessel);
                    parcels.used(vessel.parcel());
                } catch (IOException | IllegalArgumentException e) {
                    problems.add("vessel " + id + " is unreadable and ignored: " + e.getMessage());
                }
            });
        }
    }

    public List<String> problems() {
        return List.copyOf(problems);
    }

    public List<Vessel> all() {
        return List.copyOf(vessels.values());
    }

    public Optional<Vessel> get(UUID id) {
        return Optional.ofNullable(vessels.get(id));
    }

    public Optional<Vessel> ownedBy(UUID owner) {
        return Optional.ofNullable(byOwner.get(owner));
    }

    public Optional<Vessel> atParcel(int parcel) {
        return Optional.ofNullable(byParcel.get(parcel));
    }

    /** Le vaisseau du joueur ; créé à {@code at} s'il n'en a pas. */
    public Vessel obtain(UUID owner, String name, Destination at) {
        Vessel known = byOwner.get(owner);
        if (known != null) {
            return known;
        }
        Transaction transaction = new Transaction();
        int parcel = parcels.reserve(transaction);
        Vessel vessel = new Vessel(UUID.randomUUID(), owner, name, parcel, at, null);
        store.commit(transaction.put(key(vessel.id()), encode(vessel)));
        parcels.used(parcel);
        index(vessel);
        return vessel;
    }

    public Vessel depart(UUID id, Vessel.Voyage voyage) {
        Vessel vessel = require(id);
        if (vessel.travelling()) {
            throw new IllegalArgumentException("the shuttle is already travelling");
        }
        return write(new Vessel(id, vessel.owner(), vessel.name(), vessel.parcel(), vessel.at(), voyage));
    }

    /** Pose les vaisseaux arrivés à {@code time} et les rend. */
    public List<Vessel> arrive(double time) {
        List<Vessel> arrived = new ArrayList<>();
        for (Vessel vessel : List.copyOf(vessels.values())) {
            if (vessel.travelling() && time >= vessel.voyage().arrival()) {
                arrived.add(write(new Vessel(vessel.id(), vessel.owner(), vessel.name(), vessel.parcel(),
                        vessel.voyage().to(), null)));
            }
        }
        return arrived;
    }

    /** Change le lieu d'un vaisseau à l'arrêt, par exemple quand sa station disparaît. */
    public Vessel move(UUID id, Destination at) {
        Vessel vessel = require(id);
        return write(new Vessel(id, vessel.owner(), vessel.name(), vessel.parcel(), at, null));
    }

    public void setReturnPad(UUID player, Pad pad) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            out.writeUTF(pad.dimension().toString());
            out.writeInt(pad.x());
            out.writeInt(pad.y());
            out.writeInt(pad.z());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        store.commit(new Transaction().put(padKey(player), bytes.toByteArray()));
    }

    public Optional<Pad> returnPad(UUID player) {
        return store.get(padKey(player)).flatMap(bytes -> {
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
                return in.readByte() != VERSION ? Optional.empty()
                        : Optional.of(new Pad(Id.parse(in.readUTF()), in.readInt(), in.readInt(), in.readInt()));
            } catch (IOException | IllegalArgumentException e) {
                return Optional.empty();
            }
        });
    }

    private static Key padKey(UUID player) {
        return new Key(PADS, player.toString().substring(0, 1), player.toString());
    }

    private Vessel require(UUID id) {
        Vessel vessel = vessels.get(id);
        if (vessel == null) {
            throw new IllegalArgumentException("no such shuttle");
        }
        return vessel;
    }

    private Vessel write(Vessel vessel) {
        store.commit(new Transaction().put(key(vessel.id()), encode(vessel)));
        index(vessel);
        return vessel;
    }

    private void index(Vessel vessel) {
        vessels.put(vessel.id(), vessel);
        byOwner.put(vessel.owner(), vessel);
        byParcel.put(vessel.parcel(), vessel);
    }

    private static Key key(UUID id) {
        return new Key(TABLE, id.toString().substring(0, 1), id.toString());
    }

    private static byte[] encode(Vessel vessel) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            write(out, vessel.owner());
            out.writeUTF(vessel.name());
            out.writeInt(vessel.parcel());
            write(out, vessel.at());
            out.writeBoolean(vessel.travelling());
            if (vessel.travelling()) {
                Vessel.Voyage voyage = vessel.voyage();
                write(out, voyage.to());
                out.writeDouble(voyage.departure());
                out.writeDouble(voyage.arrival());
                write(out, voyage.start());
                write(out, voyage.end());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static Vessel decode(UUID id, byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        int version = in.readByte();
        if (version != VERSION) {
            throw new IOException("unknown vessel format " + version);
        }
        UUID owner = readUuid(in);
        String name = in.readUTF();
        int parcel = in.readInt();
        Destination at = readDestination(in);
        Vessel.Voyage voyage = null;
        if (in.readBoolean()) {
            voyage = new Vessel.Voyage(readDestination(in), in.readDouble(), in.readDouble(), readPos(in),
                    readPos(in));
        }
        return new Vessel(id, owner, name, parcel, at, voyage);
    }

    private static void write(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static void write(DataOutputStream out, Destination destination) throws IOException {
        if (destination instanceof Destination.Orbit orbit) {
            out.writeByte(0);
            out.writeUTF(orbit.body().toString());
        } else if (destination instanceof Destination.Dock dock) {
            out.writeByte(1);
            write(out, dock.station());
        } else {
            out.writeByte(2);
            out.writeUTF(((Destination.Site) destination).key());
        }
    }

    private static Destination readDestination(DataInputStream in) throws IOException {
        return switch (in.readByte()) {
            case 0 -> new Destination.Orbit(Id.parse(in.readUTF()));
            case 1 -> new Destination.Dock(readUuid(in));
            case 2 -> new Destination.Site(in.readUTF());
            default -> throw new IOException("unknown destination");
        };
    }

    private static void write(DataOutputStream out, SpacePos pos) throws IOException {
        out.writeLong(pos.x());
        out.writeLong(pos.y());
        out.writeLong(pos.z());
    }

    private static SpacePos readPos(DataInputStream in) throws IOException {
        return new SpacePos(in.readLong(), in.readLong(), in.readLong());
    }
}
