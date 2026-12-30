package fr.eriniumgroup.space.core.holds;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Les prises de chunks et leur sauvegarde (table {@code holds}) : le registre qui fait foi de ce que le moteur doit tenir
 * chargé. Les billets de Minecraft n'en sont que l'effet, et sont jugés contre lui au chargement d'un monde.
 *
 * <p>Pur : il ne sait rien de Minecraft. Il compte les plafonds (en chunks, par propriétaire et au total) et dit quelles
 * prises sont échues. Comme les autres registres, les changements se font dans la transaction de l'appelant ; si le lot
 * est abandonné, la mémoire revient à ce qu'elle était. Un enregistrement illisible, ou écrit par un moteur plus
 * récent, est signalé par {@link #problems()}, ignoré et laissé tel quel.
 */
public final class HoldLedger {
    private static final String TABLE = "holds";
    private static final String SHARD = "all";
    private static final int FORMAT = 1;

    private final Records store;
    private final Map<UUID, HoldRecord> records = new TreeMap<>();
    private final List<Notice> problems = new ArrayList<>();
    private long revision;

    /**
     * Relit les prises écrites.
     *
     * @param store le magasin
     */
    public HoldLedger(Records store) {
        this.store = store;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((name, bytes) -> {
                try {
                    UUID id = UUID.fromString(name);
                    records.put(id, Wire.read(bytes, in -> decode(id, in)));
                } catch (IOException | RuntimeException e) {
                    problems.add(Notice.of("data.hold", "chunk hold %1$s is unreadable and ignored: %2$s", name,
                            e.getMessage()));
                }
            });
        }
    }

    /** {@return ce qui n'a pas pu être relu, une ligne par enregistrement} */
    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    /** {@return un nombre qui change avec chaque changement du registre, retour d'un lot abandonné compris} */
    public long revision() {
        return revision;
    }

    /**
     * {@return la prise portant cet identifiant}
     *
     * @param id l'identifiant
     */
    public Optional<HoldRecord> get(UUID id) {
        return Optional.ofNullable(records.get(id));
    }

    /** {@return toutes les prises, par identifiant} */
    public List<HoldRecord> all() {
        return List.copyOf(records.values());
    }

    /**
     * {@return les prises de ce propriétaire}
     *
     * @param owner le propriétaire
     */
    public List<HoldRecord> heldBy(UUID owner) {
        return records.values().stream().filter(hold -> hold.owner().equals(owner)).toList();
    }

    /**
     * {@return les prises de ce monde}
     *
     * @param dimension le monde
     */
    public List<HoldRecord> in(Id dimension) {
        return records.values().stream().filter(hold -> hold.dimension().equals(dimension)).toList();
    }

    /**
     * {@return les chunks tenus par ce propriétaire, saturé au plus grand long}
     *
     * @param owner le propriétaire
     */
    public long chunksOf(UUID owner) {
        return sum(heldBy(owner));
    }

    /** {@return les chunks tenus, tous propriétaires ensemble, saturé au plus grand long} */
    public long chunksTotal() {
        return sum(records.values());
    }

    /**
     * Ajoute une prise, si les plafonds le permettent.
     *
     * @param hold        la prise
     * @param maxPerOwner le plus de chunks qu'un propriétaire tient, 0 ou moins pour aucune limite
     * @param maxTotal    le plus de chunks tenus en tout, 0 ou moins pour aucune limite
     * @return la prise
     * @throws Refused                  {@code LIMIT_REACHED} si un plafond serait dépassé ; rien n'est changé
     * @throws IllegalArgumentException si cet identifiant est déjà pris
     */
    public HoldRecord add(HoldRecord hold, long maxPerOwner, long maxTotal) {
        if (records.containsKey(hold.id())) {
            throw new IllegalArgumentException("the hold " + hold.id() + " already exists");
        }
        if (maxPerOwner > 0 && saturate(chunksOf(hold.owner()), hold.chunks()) > maxPerOwner) {
            throw new Refused(Refused.Reason.LIMIT_REACHED, "the owner would hold " + saturate(chunksOf(hold.owner()), hold.chunks())
                    + " chunks, at most " + maxPerOwner + " (chunks.maxPerOwner)");
        }
        if (maxTotal > 0 && saturate(chunksTotal(), hold.chunks()) > maxTotal) {
            throw new Refused(Refused.Reason.LIMIT_REACHED, "the server would hold " + saturate(chunksTotal(), hold.chunks())
                    + " chunks, at most " + maxTotal + " (chunks.maxTotal)");
        }
        Transaction write = new Transaction().put(key(hold.id()), Wire.bytes(out -> encode(out, hold)));
        remember(hold.id());
        records.put(hold.id(), hold);
        revision++;
        store.commit(write);
        return hold;
    }

    /**
     * Oublie une prise.
     *
     * @param id l'identifiant
     * @return vrai si elle y était
     */
    public boolean remove(UUID id) {
        if (!records.containsKey(id)) {
            return false;
        }
        Transaction write = new Transaction().remove(key(id));
        remember(id);
        records.remove(id);
        revision++;
        store.commit(write);
        return true;
    }

    /**
     * {@return les prises dont la fin est arrivée ou passée}
     *
     * @param time l'heure à laquelle on compare (celle du monde réel pour le moteur)
     */
    public List<HoldRecord> due(double time) {
        return records.values().stream().filter(hold -> hold.expires() && hold.expiresAt() <= time).toList();
    }

    /** Si le lot en cours est abandonné, cette prise revient à ce qu'elle est maintenant. */
    private void remember(UUID id) {
        HoldRecord before = records.get(id);
        store.onRollback(() -> {
            if (before == null) {
                records.remove(id);
            } else {
                records.put(id, before);
            }
            revision++;
        });
    }

    private static long sum(Iterable<HoldRecord> holds) {
        long total = 0;
        for (HoldRecord hold : holds) {
            total = saturate(total, hold.chunks());
        }
        return total;
    }

    private static long saturate(long a, long b) {
        long sum = a + b;
        return sum < 0 ? Long.MAX_VALUE : sum;
    }

    private static Key key(UUID id) {
        return new Key(TABLE, SHARD, id.toString());
    }

    private static void encode(DataOutputStream out, HoldRecord hold) throws IOException {
        out.writeInt(FORMAT);
        Wire.uuid(out, hold.owner());
        Wire.id(out, hold.dimension());
        out.writeInt(hold.minX());
        out.writeInt(hold.minZ());
        out.writeInt(hold.maxX());
        out.writeInt(hold.maxZ());
        out.writeBoolean(hold.ticking());
        out.writeDouble(hold.expiresAt());
        Wire.text(out, hold.reason());
    }

    private static HoldRecord decode(UUID id, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown hold format " + format);
        }
        UUID owner = Wire.uuid(in);
        Id dimension = Wire.id(in);
        int minX = in.readInt();
        int minZ = in.readInt();
        int maxX = in.readInt();
        int maxZ = in.readInt();
        boolean ticking = in.readBoolean();
        double expiresAt = in.readDouble();
        return new HoldRecord(id, owner, dimension, minX, minZ, maxX, maxZ, ticking, expiresAt, Wire.text(in));
    }
}
