package fr.eriniumgroup.space.core.sites;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Anchor;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Les lieux visités, chacun écrit aussitôt. */
public final class SiteRegistry {
    private static final String TABLE = "sites";
    private static final int VERSION = 1;

    private final RecordStore store;
    private final ParcelAllocator parcels;
    private final Map<String, Site> byKey = new HashMap<>();
    private final List<String> problems = new ArrayList<>();

    public SiteRegistry(RecordStore store, ParcelAllocator parcels) {
        this.store = store;
        this.parcels = parcels;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((key, bytes) -> {
                try {
                    Site site = decode(key, bytes);
                    byKey.put(key, site);
                    parcels.used(site.parcel());
                } catch (IOException | IllegalArgumentException e) {
                    problems.add("unreadable site " + key + ": " + e.getMessage());
                }
            });
        }
    }

    /** Le lieu de cette clé, créé avec une parcelle s'il n'existe pas encore. */
    public Site materialise(String key, String name, Anchor anchor, double now, double lifetime) {
        Site existing = byKey.get(key);
        if (existing != null) {
            return existing;
        }
        Transaction transaction = new Transaction();
        int parcel = parcels.reserve(transaction);
        Site site = new Site(key, name, anchor, parcel, now, now + lifetime);
        transaction.put(key(key), encode(site));
        store.commit(transaction);
        parcels.used(parcel);
        byKey.put(key, site);
        return site;
    }

    /** Un joueur y a changé quelque chose : ce lieu n'expire plus jamais. */
    public void keep(String key) {
        Site site = byKey.get(key);
        if (site != null && !site.permanent()) {
            Site kept = new Site(site.key(), site.name(), site.anchor(), site.parcel(), site.createdAt(),
                    Double.POSITIVE_INFINITY);
            store.commit(new Transaction().put(key(key), encode(kept)));
            byKey.put(key, kept);
        }
    }

    public List<Site> expired(double now) {
        return byKey.values().stream().filter(site -> site.expiresAt() <= now).toList();
    }

    public void forget(String key) {
        if (byKey.containsKey(key)) {
            store.commit(new Transaction().remove(key(key)));
            byKey.remove(key);
        }
    }

    public Optional<Site> get(String key) {
        return Optional.ofNullable(byKey.get(key));
    }

    public Optional<Site> atParcel(int parcel) {
        return byKey.values().stream().filter(site -> site.parcel() == parcel).findFirst();
    }

    public List<Site> all() {
        return List.copyOf(byKey.values());
    }

    public List<String> problems() {
        return List.copyOf(problems);
    }

    private static Key key(String key) {
        return new Key(TABLE, Integer.toString(Math.floorMod(key.hashCode(), 16)), key);
    }

    private static byte[] encode(Site site) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            out.writeUTF(site.name());
            out.writeUTF(site.anchor().body().toString());
            OrbitElements o = site.anchor().orbit();
            out.writeDouble(o.semiMajorAxis());
            out.writeDouble(o.eccentricity());
            out.writeDouble(o.inclination());
            out.writeDouble(o.ascendingNode());
            out.writeDouble(o.argumentOfPeriapsis());
            out.writeDouble(o.meanAnomalyAtEpoch());
            out.writeDouble(o.period());
            out.writeInt(site.parcel());
            out.writeDouble(site.createdAt());
            out.writeDouble(site.expiresAt());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static Site decode(String key, byte[] bytes) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int version = in.readByte();
            if (version != VERSION) {
                throw new IllegalArgumentException("written by another version of the mod: " + version);
            }
            String name = in.readUTF();
            Id body = Id.parse(in.readUTF());
            OrbitElements orbit = new OrbitElements(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(),
                    in.readDouble(), in.readDouble(), in.readDouble());
            return new Site(key, name, new Anchor(body, orbit), in.readInt(), in.readDouble(), in.readDouble());
        }
    }
}
