package fr.eriniumgroup.space.core.sectors;

import static java.nio.charset.StandardCharsets.UTF_8;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Les secteurs, creux : seuls ceux qui contiennent quelque chose ou sont retenus existent. Un secteur vidé n'est
 * supprimé qu'après un délai, et jamais tant qu'une raison le retient. Chaque changement est écrit aussitôt.
 */
public final class SectorStore {
    private static final String TABLE = "sectors/";
    private static final int REGION = 8;
    private static final int VERSION = 1;

    private final RecordStore store;
    private final int sectorSize;
    private final double emptyGrace;
    private final Set<SectorPos> known = new HashSet<>();
    private final Map<SectorPos, Sector> loaded = new HashMap<>();

    private static final class Sector {
        final Map<UUID, StaticObject> objects = new LinkedHashMap<>();
        final Set<String> holds = new TreeSet<>();
        /** Date à laquelle il est devenu vide ; NaN s'il ne l'est pas ou n'a pas encore été daté. */
        double emptySince = Double.NaN;

        boolean isEmpty() {
            return objects.isEmpty() && holds.isEmpty();
        }

        Sector copy() {
            Sector copy = new Sector();
            copy.objects.putAll(objects);
            copy.holds.addAll(holds);
            copy.emptySince = emptySince;
            return copy;
        }
    }

    public SectorStore(RecordStore store, int sectorSize, double emptyGraceSeconds) throws IOException {
        if (sectorSize < 16 || sectorSize > 1 << 20) {
            throw new IllegalArgumentException("sector size out of range: " + sectorSize);
        }
        this.store = store;
        this.sectorSize = sectorSize;
        this.emptyGrace = emptyGraceSeconds;
        checkSectorSize();
        indexExisting();
    }

    private void checkSectorSize() {
        Key key = new Key("meta", "world", "sector_size");
        Optional<byte[]> saved = store.get(key);
        if (saved.isEmpty()) {
            if (store.tables().stream().anyMatch(table -> table.startsWith(TABLE))) {
                throw new IllegalStateException("the sector size record of this world is lost; restore it from a "
                        + "backup before opening sectors");
            }
            store.commit(new Transaction().put(key, Integer.toString(sectorSize).getBytes(UTF_8)));
            return;
        }
        String previous = new String(saved.get(), UTF_8);
        if (!previous.equals(Integer.toString(sectorSize))) {
            throw new IllegalStateException("this world was created with sectors of " + previous
                    + " blocks, the configuration says " + sectorSize + "; set it back to " + previous);
        }
    }

    private void indexExisting() {
        for (String table : store.tables()) {
            if (table.startsWith(TABLE)) {
                Id frame = Id.parse(table.substring(TABLE.length()));
                for (String shard : store.shards(table)) {
                    for (String id : store.readShard(table, shard).keySet()) {
                        String[] parts = id.split(",");
                        known.add(new SectorPos(frame, Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                                Integer.parseInt(parts[2])));
                    }
                }
            }
        }
    }

    public void put(Id frame, StaticObject object) {
        SectorPos pos = SectorPos.of(frame, object.position(), sectorSize);
        Sector sector = load(pos).copy();
        sector.objects.put(object.id(), object);
        sector.emptySince = Double.NaN;
        save(Map.of(pos, sector), Set.of());
    }

    public Optional<StaticObject> find(SectorPos pos, UUID id) {
        return Optional.ofNullable(load(pos).objects.get(id));
    }

    public List<StaticObject> objects(SectorPos pos) {
        return new ArrayList<>(load(pos).objects.values());
    }

    /** Les objets à moins de {@code radius} du centre. Ne parcourt que les secteurs qui existent. */
    public List<StaticObject> near(Id frame, Vec3d center, double radius) {
        List<StaticObject> found = new ArrayList<>();
        for (SectorPos pos : known) {
            if (pos.frame().equals(frame) && distanceToSector(pos, center) <= radius) {
                for (StaticObject object : load(pos).objects.values()) {
                    if (object.position().minus(center).length() <= radius) {
                        found.add(object);
                    }
                }
            }
        }
        return found;
    }

    /** Déplace un objet ; le changement de secteur est une seule transaction. */
    public void move(SectorPos from, UUID id, Id toFrame, Vec3d toPosition) {
        StaticObject object = load(from).objects.get(id);
        if (object == null) {
            throw new IllegalArgumentException("no object " + id + " in " + from);
        }
        StaticObject moved = new StaticObject(id, object.type(), toPosition, object.expiresAt(), object.data());
        SectorPos to = SectorPos.of(toFrame, toPosition, sectorSize);
        Map<SectorPos, Sector> changes = new LinkedHashMap<>();
        Sector source = load(from).copy();
        source.objects.remove(id);
        changes.put(from, source);
        Sector target = to.equals(from) ? source : load(to).copy();
        target.objects.put(id, moved);
        target.emptySince = Double.NaN;
        changes.put(to, target);
        save(changes, Set.of());
    }

    public void remove(SectorPos pos, UUID id, double now) {
        if (load(pos).objects.containsKey(id)) {
            Sector sector = load(pos).copy();
            sector.objects.remove(id);
            stampIfEmpty(sector, now);
            save(Map.of(pos, sector), Set.of());
        }
    }

    /** Retient un secteur : événement prévu, référence, simulation en cours. */
    public void hold(SectorPos pos, String reason) {
        Sector sector = load(pos).copy();
        sector.holds.add(reason);
        sector.emptySince = Double.NaN;
        save(Map.of(pos, sector), Set.of());
    }

    public void release(SectorPos pos, String reason, double now) {
        if (load(pos).holds.contains(reason)) {
            Sector sector = load(pos).copy();
            sector.holds.remove(reason);
            stampIfEmpty(sector, now);
            save(Map.of(pos, sector), Set.of());
        }
    }

    /** Retire les objets expirés et supprime les secteurs vides depuis assez longtemps. Rend le nombre d'objets. */
    public int sweep(double now) {
        int expired = 0;
        for (SectorPos pos : new ArrayList<>(known)) {
            boolean wasLoaded = loaded.containsKey(pos);
            Sector sector = load(pos).copy();
            int before = sector.objects.size();
            sector.objects.values().removeIf(object -> object.expiresAt() <= now);
            int removed = before - sector.objects.size();
            boolean stamped = stampIfEmpty(sector, now);
            boolean delete = sector.isEmpty() && now - sector.emptySince >= emptyGrace;
            if (delete) {
                save(Map.of(pos, sector), Set.of(pos));
            } else if (removed > 0 || stamped) {
                save(Map.of(pos, sector), Set.of());
            }
            expired += removed;
            if (!wasLoaded) {
                loaded.remove(pos);
            }
        }
        return expired;
    }

    public SectorState state(SectorPos pos) {
        if (!known.contains(pos)) {
            return SectorState.ABSENT;
        }
        Sector sector = loaded.get(pos);
        if (sector == null) {
            return SectorState.STORED;
        }
        return sector.holds.isEmpty() ? SectorState.LOADED : SectorState.ACTIVE;
    }

    public void unload(SectorPos pos) {
        loaded.remove(pos);
    }

    public Set<SectorPos> known() {
        return Set.copyOf(known);
    }

    public int loadedCount() {
        return loaded.size();
    }

    private static boolean stampIfEmpty(Sector sector, double now) {
        if (sector.isEmpty() && Double.isNaN(sector.emptySince)) {
            sector.emptySince = now;
            return true;
        }
        return false;
    }

    private double distanceToSector(SectorPos pos, Vec3d point) {
        double dx = gap(point.x(), pos.x());
        double dy = gap(point.y(), pos.y());
        double dz = gap(point.z(), pos.z());
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private double gap(double value, int index) {
        double low = (double) index * sectorSize;
        return Math.max(0, Math.max(low - value, value - (low + sectorSize)));
    }

    private static Key key(SectorPos pos) {
        String region = "r." + Math.floorDiv(pos.x(), REGION) + "." + Math.floorDiv(pos.y(), REGION) + "."
                + Math.floorDiv(pos.z(), REGION);
        return new Key(TABLE + pos.frame(), region, pos.x() + "," + pos.y() + "," + pos.z());
    }

    private Sector load(SectorPos pos) {
        Sector sector = loaded.get(pos);
        if (sector != null) {
            return sector;
        }
        Optional<byte[]> saved = store.get(key(pos));
        if (saved.isEmpty()) {
            return new Sector();
        }
        sector = decode(saved.get());
        loaded.put(pos, sector);
        return sector;
    }

    private void save(Map<SectorPos, Sector> changes, Set<SectorPos> deletions) {
        Transaction transaction = new Transaction();
        changes.forEach((pos, sector) -> {
            if (deletions.contains(pos)) {
                transaction.remove(key(pos));
            } else {
                transaction.put(key(pos), encode(sector));
            }
        });
        try {
            store.commit(transaction);
        } catch (UncheckedIOException e) {
            // Le journal a pu appliquer tout ou rien : on oublie la mémoire et on relira le disque.
            changes.keySet().forEach(pos -> {
                loaded.remove(pos);
                known.add(pos);
            });
            throw e;
        }
        changes.forEach((pos, sector) -> {
            if (deletions.contains(pos)) {
                known.remove(pos);
                loaded.remove(pos);
            } else {
                known.add(pos);
                loaded.put(pos, sector);
            }
        });
    }

    private static byte[] encode(Sector sector) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            out.writeDouble(sector.emptySince);
            out.writeInt(sector.holds.size());
            for (String hold : sector.holds) {
                out.writeUTF(hold);
            }
            out.writeInt(sector.objects.size());
            for (StaticObject object : sector.objects.values()) {
                out.writeLong(object.id().getMostSignificantBits());
                out.writeLong(object.id().getLeastSignificantBits());
                out.writeUTF(object.type().toString());
                out.writeDouble(object.position().x());
                out.writeDouble(object.position().y());
                out.writeDouble(object.position().z());
                out.writeDouble(object.expiresAt());
                out.writeInt(object.data().length);
                out.write(object.data());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static Sector decode(byte[] data) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            int version = in.readByte();
            if (version != VERSION) {
                throw new IllegalStateException("sector written by another version of the mod: " + version);
            }
            Sector sector = new Sector();
            sector.emptySince = in.readDouble();
            for (int i = in.readInt(); i > 0; i--) {
                sector.holds.add(in.readUTF());
            }
            for (int i = in.readInt(); i > 0; i--) {
                UUID id = new UUID(in.readLong(), in.readLong());
                Id type = Id.parse(in.readUTF());
                Vec3d position = new Vec3d(in.readDouble(), in.readDouble(), in.readDouble());
                double expiresAt = in.readDouble();
                byte[] payload = in.readNBytes(in.readInt());
                sector.objects.put(id, new StaticObject(id, type, position, expiresAt, payload));
            }
            return sector;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
