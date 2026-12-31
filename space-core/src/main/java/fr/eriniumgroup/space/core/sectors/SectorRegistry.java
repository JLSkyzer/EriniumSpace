package fr.eriniumgroup.space.core.sectors;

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
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;

/**
 * Les secteurs déjà remplis et leur sauvegarde. Ce qu'ils contiennent est aux objets, qui disent de quel secteur ils
 * viennent : les deux s'écrivent dans le même lot.
 *
 * <p>Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé et laissé tel quel ; son secteur
 * passe pour rempli par on ne sait qui, et rien n'y est ajouté ni repris.
 */
public final class SectorRegistry {
    private static final String TABLE = "sectors";
    private static final int FORMAT = 1;
    /** Les secteurs voisins partagent un fragment, donc un fichier, par cubes de seize. */
    private static final int SHARD_BITS = 4;

    /** Les secteurs remplis d'un même repère, et une boîte qui les contient tous : elle grandit, sans jamais rétrécir. */
    private static final class Frame {
        final Set<SectorKey> sectors = new HashSet<>();
        final double[] low = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        final double[] high = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};

        void add(SectorKey key) {
            sectors.add(key);
            for (int i = 0; i < 3; i++) {
                low[i] = Math.min(low[i], axis(key, i));
                high[i] = Math.max(high[i], axis(key, i));
            }
        }

        /** Faux si tous sont hors de portée. */
        boolean mayReach(SectorKey centre, double sectorsAway) {
            for (int i = 0; i < 3; i++) {
                double at = axis(centre, i);
                if (at + sectorsAway < low[i] || at - sectorsAway > high[i]) {
                    return false;
                }
            }
            return true;
        }

        private static double axis(SectorKey key, int axis) {
            return axis == 0 ? key.x() : axis == 1 ? key.y() : key.z();
        }
    }

    private final Records store;
    private final Map<SectorKey, SectorRecord> sectors = new LinkedHashMap<>();
    private final Map<Ref, Frame> frames = new HashMap<>();
    /** Ceux qui dorment sans qu'on y ait touché, par l'heure où ils se sont endormis. */
    private final NavigableMap<Double, Set<SectorKey>> resting = new TreeMap<>();
    private final Set<SectorKey> unreadable = new HashSet<>();
    private final List<Notice> problems = new ArrayList<>();
    /** L'arête que dit un enregistrement d'un moteur plus récent ; 0 si aucun ne l'a dite. */
    private int newerSize;

    /** @param now l'heure de l'univers, à laquelle s'endort un secteur que l'arrêt du serveur a trouvé éveillé */
    public SectorRegistry(Records store, double now) {
        this.store = store;
        List<SectorRecord> awake = new ArrayList<>();
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((id, bytes) -> {
                SectorKey key = null;
                try {
                    key = parse(id);
                    SectorKey known = key;
                    SectorRecord sector = Wire.read(bytes, in -> decode(known, in));
                    index(sector);
                    if (sector.awake()) {
                        awake.add(sector);
                    }
                } catch (IOException | RuntimeException e) {
                    if (key != null) {
                        unreadable.add(key);
                        newerSize = Math.max(newerSize, newerSize(bytes));
                    }
                    problems.add(Notice.of("data.sector", "sector %1$s is unreadable and ignored: %2$s", id,
                            e.getMessage()));
                }
            });
        }
        awake.forEach(sector -> write(sector.at(now)));
    }

    /** {@return combien d'enregistrements restent sur le disque sans qu'on sache les lire : ce qu'ils disent manque ici} */
    public int unreadable() {
        return problems.size();
    }

    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    public boolean isEmpty() {
        return sectors.isEmpty() && unreadable.isEmpty();
    }

    /**
     * {@return l'arête des secteurs de ce monde, en mètres} Vide tant qu'aucun n'est rempli, ou si aucun de ceux qui le
     * sont ne la dit.
     */
    public OptionalInt size() {
        int size = sectors.isEmpty() ? newerSize : sectors.values().iterator().next().size();
        return size > 0 ? OptionalInt.of(size) : OptionalInt.empty();
    }

    public Optional<SectorRecord> get(SectorKey key) {
        return Optional.ofNullable(sectors.get(key));
    }

    /** {@return si un enregistrement qu'on ne sait pas lire tient cette place} */
    public boolean unreadable(SectorKey key) {
        return unreadable.contains(key);
    }

    public Collection<SectorRecord> all() {
        return List.copyOf(sectors.values());
    }

    /** {@return les repères où un secteur au moins est rempli} */
    public Set<Ref> frames() {
        return Set.copyOf(frames.keySet());
    }

    /** {@return les secteurs remplis à cette distance de celui-ci, en mètres, dans le même repère} */
    public Set<SectorKey> near(SectorKey centre, double radius) {
        Frame frame = frames.get(centre.frame());
        if (frame == null) {
            return Set.of();
        }
        int size = size().orElseThrow();
        double reach = radius / size;
        if (!frame.mayReach(centre, reach)) {
            return Set.of();
        }
        Set<SectorKey> found = new HashSet<>();
        // Parcourir la boule ou les secteurs remplis : le moins nombreux des deux.
        if (4.2 * Math.pow(reach + 1, 3) < frame.sectors.size()) {
            int across = (int) reach;
            for (int x = -across; x <= across; x++) {
                for (int y = -across; y <= across; y++) {
                    for (int z = -across; z <= across; z++) {
                        SectorKey key = new SectorKey(centre.frame(), centre.x() + x, centre.y() + y, centre.z() + z);
                        if (frame.sectors.contains(key) && SectorWalk.covers(centre, key, radius, size)) {
                            found.add(key);
                        }
                    }
                }
            }
        } else {
            for (SectorKey key : frame.sectors) {
                if (SectorWalk.covers(centre, key, radius, size)) {
                    found.add(key);
                }
            }
        }
        return found;
    }

    /**
     * Note que ce remplisseur est passé ; le secteur est éveillé.
     *
     * @throws IllegalStateException si un enregistrement illisible tient cette place
     */
    public SectorRecord fill(SectorKey key, Id filler, int size) {
        if (unreadable.contains(key)) {
            throw new IllegalStateException("sector " + id(key) + " has a record this engine cannot read");
        }
        SectorRecord known = sectors.get(key);
        Set<Id> fillers = new LinkedHashSet<>(known == null ? Set.of() : known.filledBy());
        fillers.add(filler);
        return write((known == null ? new SectorRecord(key, size, fillers, 0, false) : known.with(fillers))
                .at(Double.POSITIVE_INFINITY));
    }

    /** {@return vrai si c'est la première fois que quelqu'un d'autre qu'un remplisseur y change quelque chose} */
    public boolean touch(SectorKey key) {
        SectorRecord known = sectors.get(key);
        if (known == null || known.touched()) {
            return false;
        }
        write(known.changed());
        return true;
    }

    public void wake(SectorKey key) {
        rest(key, Double.POSITIVE_INFINITY);
    }

    public void rest(SectorKey key, double now) {
        SectorRecord known = sectors.get(key);
        if (known != null && known.lastActivity() != now) {
            write(known.at(now));
        }
    }

    public void remove(SectorKey key) {
        if (sectors.containsKey(key)) {
            remember(key);
            unindex(key);
            store.commit(new Transaction().remove(address(key)));
        }
    }

    /** {@return ceux où personne n'a rien touché et qui dorment depuis cette heure au moins, les plus anciens d'abord} */
    public List<SectorKey> untouchedSince(double time) {
        List<SectorKey> found = new ArrayList<>();
        resting.headMap(time, true).values().forEach(found::addAll);
        return found;
    }

    private SectorRecord write(SectorRecord sector) {
        byte[] bytes = Wire.bytes(out -> encode(out, sector));
        remember(sector.key());
        unindex(sector.key());
        index(sector);
        store.commit(new Transaction().put(address(sector.key()), bytes));
        return sector;
    }

    /** Si le lot en cours est abandonné, ce secteur revient à ce qu'il est maintenant. */
    private void remember(SectorKey key) {
        SectorRecord before = sectors.get(key);
        store.onRollback(() -> {
            unindex(key);
            if (before != null) {
                index(before);
            }
        });
    }

    private void index(SectorRecord sector) {
        SectorKey key = sector.key();
        sectors.put(key, sector);
        frames.computeIfAbsent(key.frame(), ignored -> new Frame()).add(key);
        if (!sector.touched() && !sector.awake()) {
            resting.computeIfAbsent(sector.lastActivity(), ignored -> new LinkedHashSet<>()).add(key);
        }
    }

    private void unindex(SectorKey key) {
        SectorRecord sector = sectors.remove(key);
        if (sector == null) {
            return;
        }
        Frame frame = frames.get(key.frame());
        frame.sectors.remove(key);
        if (frame.sectors.isEmpty()) {
            frames.remove(key.frame());
        }
        Set<SectorKey> since = resting.get(sector.lastActivity());
        if (since != null) {
            since.remove(key);
            if (since.isEmpty()) {
                resting.remove(sector.lastActivity());
            }
        }
    }

    private static Key address(SectorKey key) {
        String place = key.frame().kind() + " " + key.frame().key() + " " + (key.x() >> SHARD_BITS) + " "
                + (key.y() >> SHARD_BITS) + " " + (key.z() >> SHARD_BITS);
        return new Key(TABLE, String.format("%02x", (place.hashCode() ^ place.hashCode() >>> 16) & 0xFF), id(key));
    }

    /** Le secteur se lit dans la clé : on sait lequel c'est, même quand son contenu ne se lit pas. */
    private static String id(SectorKey key) {
        return key.x() + " " + key.y() + " " + key.z() + " " + key.frame().kind() + " " + key.frame().key();
    }

    private static SectorKey parse(String id) {
        String[] parts = id.split(" ", 5);
        if (parts.length < 5) {
            throw new IllegalArgumentException("not a sector: " + id);
        }
        return new SectorKey(new Ref(Id.parse(parts[3]), parts[4]), Long.parseLong(parts[0]), Long.parseLong(parts[1]),
                Long.parseLong(parts[2]));
    }

    /** Le format puis l'arête : ces deux nombres gardent leur place dans tout format à venir (voir {@code newerSize}). */
    private static void encode(DataOutputStream out, SectorRecord sector) throws IOException {
        out.writeInt(FORMAT);
        out.writeInt(sector.size());
        out.writeInt(sector.filledBy().size());
        for (Id filler : sector.filledBy()) {
            Wire.id(out, filler);
        }
        out.writeDouble(sector.lastActivity());
        out.writeBoolean(sector.touched());
    }

    private static SectorRecord decode(SectorKey key, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown sector format " + format);
        }
        int size = in.readInt();
        int count = in.readInt();
        Set<Id> fillers = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            fillers.add(Wire.id(in));
        }
        return new SectorRecord(key, size, fillers, in.readDouble(), in.readBoolean());
    }

    /** {@return l'arête que dit cet enregistrement s'il est d'un format plus récent, 0 s'il est abîmé} */
    private static int newerSize(byte[] bytes) {
        ByteBuffer start = ByteBuffer.wrap(bytes);
        return bytes.length >= 2 * Integer.BYTES && start.getInt() > FORMAT ? Math.max(0, start.getInt()) : 0;
    }
}
