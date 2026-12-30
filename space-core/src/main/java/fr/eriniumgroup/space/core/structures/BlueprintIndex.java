package fr.eriniumgroup.space.core.structures;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Le registre des plans (table {@code blueprints}) : ce qu'on sait de chacun sans ouvrir son fichier. Les fichiers
 * font foi, le registre n'en est que la liste ; le service des constructions le recoupe avec le dossier au démarrage.
 *
 * <p>Comme les autres registres, les changements se font dans la transaction de l'appelant ; si le lot est abandonné,
 * la mémoire revient à ce qu'elle était. Un enregistrement illisible, ou écrit par un moteur plus récent, est signalé par
 * {@link #problems()}, ignoré et laissé tel quel.
 */
public final class BlueprintIndex {
    private static final String TABLE = "blueprints";
    private static final int FORMAT = 1;

    private final Records store;
    private final Map<Id, BlueprintEntry> entries = new TreeMap<>();
    private final List<Notice> problems = new ArrayList<>();
    private long revision;

    /**
     * Relit les plans notés.
     *
     * @param store le magasin
     */
    public BlueprintIndex(Records store) {
        this.store = store;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach((name, bytes) -> {
                try {
                    Id id = Id.parse(name);
                    entries.put(id, Wire.read(bytes, in -> decode(id, in)));
                } catch (IOException | RuntimeException e) {
                    problems.add(Notice.of("data.blueprint", "blueprint %1$s is unreadable in the index and ignored: %2$s",
                            name, e.getMessage()));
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
     * {@return ce plan}
     *
     * @param id son identifiant
     */
    public Optional<BlueprintEntry> get(Id id) {
        return Optional.ofNullable(entries.get(id));
    }

    /** {@return tous les plans, par identifiant} */
    public List<BlueprintEntry> all() {
        return List.copyOf(entries.values());
    }

    /**
     * Note un plan, ou remplace sa notice.
     *
     * @param entry le plan
     * @throws IllegalArgumentException si l'identifiant ne peut pas servir de clé d'enregistrement
     */
    public void put(BlueprintEntry entry) {
        Transaction write = new Transaction().put(key(entry.id()), Wire.bytes(out -> encode(out, entry)));
        remember(entry.id());
        entries.put(entry.id(), entry);
        revision++;
        store.commit(write);
    }

    /**
     * Oublie un plan.
     *
     * @param id son identifiant
     * @return vrai s'il y était
     */
    public boolean remove(Id id) {
        if (!entries.containsKey(id)) {
            return false;
        }
        Transaction write = new Transaction().remove(key(id));
        remember(id);
        entries.remove(id);
        revision++;
        store.commit(write);
        return true;
    }

    private void remember(Id id) {
        BlueprintEntry before = entries.get(id);
        store.onRollback(() -> {
            if (before == null) {
                entries.remove(id);
            } else {
                entries.put(id, before);
            }
            revision++;
        });
    }

    private static Key key(Id id) {
        return new Key(TABLE, id.namespace(), id.toString());
    }

    private static void encode(DataOutputStream out, BlueprintEntry entry) throws IOException {
        out.writeInt(FORMAT);
        out.writeInt(entry.sizeX());
        out.writeInt(entry.sizeY());
        out.writeInt(entry.sizeZ());
        out.writeInt(entry.blocks());
        out.writeInt(entry.entities());
        out.writeLong(entry.bytes());
        out.writeDouble(entry.createdAt());
        out.writeInt(entry.meta().size());
        for (Map.Entry<String, String> meta : new TreeMap<>(entry.meta()).entrySet()) {
            Wire.text(out, meta.getKey());
            Wire.text(out, meta.getValue());
        }
    }

    private static BlueprintEntry decode(Id id, DataInputStream in) throws IOException {
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("unknown blueprint index format " + format);
        }
        int sizeX = in.readInt();
        int sizeY = in.readInt();
        int sizeZ = in.readInt();
        int blocks = in.readInt();
        int entities = in.readInt();
        long bytes = in.readLong();
        double createdAt = in.readDouble();
        int count = in.readInt();
        if (count < 0 || count > in.available()) {
            throw new IOException("invalid number of meta entries " + count);
        }
        Map<String, String> meta = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            meta.put(Wire.text(in), Wire.text(in));
        }
        return new BlueprintEntry(id, sizeX, sizeY, sizeZ, blocks, entities, bytes, createdAt, meta);
    }
}
