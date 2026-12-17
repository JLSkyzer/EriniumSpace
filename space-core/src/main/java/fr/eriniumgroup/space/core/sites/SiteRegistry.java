package fr.eriniumgroup.space.core.sites;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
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
    private static final int VERSION = 2;

    private final RecordStore store;
    private final ParcelAllocator parcels;
    private final Map<String, Site> byKey = new HashMap<>();
    private final Map<Integer, Site> byParcel = new HashMap<>();
    private final List<String> problems = new ArrayList<>();

    public SiteRegistry(RecordStore store, ParcelAllocator parcels) {
        this.store = store;
        this.parcels = parcels;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((key, bytes) -> {
                try {
                    Site site = decode(key, bytes);
                    index(site);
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
        Site site = new Site(key, name, anchor, parcel, now, now + lifetime, null);
        transaction.put(key(key), encode(site));
        store.commit(transaction);
        parcels.used(parcel);
        index(site);
        return site;
    }

    /** Le lieu a désormais ses blocs et son pas de tir. */
    public void built(String key, Site.Spot pad) {
        Site site = byKey.get(key);
        if (site != null) {
            save(new Site(key, site.name(), site.anchor(), site.parcel(), site.createdAt(), site.expiresAt(), pad));
        }
    }

    private void save(Site site) {
        store.commit(new Transaction().put(key(site.key()), encode(site)));
        index(site);
    }

    private void index(Site site) {
        byKey.put(site.key(), site);
        byParcel.put(site.parcel(), site);
    }

    /** Un joueur y a changé quelque chose : ce lieu n'expire plus jamais. */
    public void keep(String key) {
        Site site = byKey.get(key);
        if (site != null && !site.permanent()) {
            save(new Site(site.key(), site.name(), site.anchor(), site.parcel(), site.createdAt(),
                    Double.POSITIVE_INFINITY, site.pad()));
        }
    }

    public List<Site> expired(double now) {
        return byKey.values().stream().filter(site -> site.expiresAt() <= now).toList();
    }

    public void forget(String key) {
        if (byKey.containsKey(key)) {
            store.commit(new Transaction().remove(key(key)));
            byParcel.remove(byKey.remove(key).parcel());
        }
    }

    public Optional<Site> get(String key) {
        return Optional.ofNullable(byKey.get(key));
    }

    public Optional<Site> atParcel(int parcel) {
        return Optional.ofNullable(byParcel.get(parcel));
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
            out.writeBoolean(site.pad() != null);
            if (site.pad() != null) {
                out.writeInt(site.pad().x());
                out.writeInt(site.pad().y());
                out.writeInt(site.pad().z());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static Site decode(String key, byte[] bytes) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int version = in.readByte();
            if (version != 1 && version != VERSION) {
                throw new IllegalArgumentException("written by another version of the mod: " + version);
            }
            String name = in.readUTF();
            Id body = Id.parse(in.readUTF());
            OrbitElements orbit = new OrbitElements(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(),
                    in.readDouble(), in.readDouble(), in.readDouble());
            int parcel = in.readInt();
            double createdAt = in.readDouble();
            double expiresAt = in.readDouble();
            Site.Spot pad = version > 1 && in.readBoolean()
                    ? new Site.Spot(in.readInt(), in.readInt(), in.readInt()) : null;
            return new Site(key, name, new Anchor(body, orbit), parcel, createdAt, expiresAt, pad);
        }
    }
}
