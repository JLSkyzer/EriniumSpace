package fr.eriniumgroup.space.core.internal;

import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Les enregistrements d'une petite table, tenus en mémoire : lus à l'ouverture, écrits à chaque changement,
 * défaits avec le lot abandonné. Chacun commence par son format ; celui qui est illisible, ou d'un format plus récent,
 * est signalé et jamais écrasé. Fil du serveur seulement.
 */
public final class Rows<V> {
    private static final String SHARD = "all";

    /** Comment une valeur est écrite et relue. */
    public interface Codec<V> {
        void write(DataOutputStream out, V value) throws IOException;

        V read(String key, DataInputStream in) throws IOException;

        /** La même, pour une table qui lit encore d'anciens formats : {@code found} est celui de l'enregistrement. */
        default V read(String key, DataInputStream in, int found) throws IOException {
            return read(key, in);
        }
    }

    private final Records store;
    private final String table;
    private final int format;
    private final Codec<V> codec;
    private final Map<String, V> rows = new LinkedHashMap<>();
    private final Set<String> unreadable = new HashSet<>();
    private final List<Notice> problems = new ArrayList<>();

    public Rows(Records store, String table, int format, Codec<V> codec) {
        this(store, table, format, format, codec);
    }

    /** @param oldest le plus ancien format encore lu ; on écrit toujours {@code format} */
    public Rows(Records store, String table, int format, int oldest, Codec<V> codec) {
        this.store = store;
        this.table = table;
        this.format = format;
        this.codec = codec;
        store.readShard(table, SHARD).forEach((key, bytes) -> {
            try {
                rows.put(key, Wire.read(bytes, in -> {
                    int found = in.readInt();
                    if (found < oldest || found > format) {
                        throw new IOException("unknown format " + found);
                    }
                    return codec.read(key, in, found);
                }));
            } catch (IOException | RuntimeException e) {
                unreadable.add(key);
                problems.add(Notice.of("data.row", "%1$s %2$s is unreadable and left as it is: %3$s", table, key,
                        e.getMessage()));
            }
        });
    }

    /** {@return combien d'enregistrements restent sur le disque sans qu'on sache les lire : ce qu'ils disent manque ici} */
    public int unreadable() {
        return problems.size();
    }

    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    public Optional<V> get(String key) {
        return Optional.ofNullable(rows.get(key));
    }

    public List<V> values() {
        return List.copyOf(rows.values());
    }

    public int size() {
        return rows.size();
    }

    /** {@return faux si un enregistrement illisible occupe cette clé : rien n'est écrit} */
    public boolean put(String key, V value) {
        if (unreadable.contains(key)) {
            return false;
        }
        byte[] bytes = Wire.bytes(out -> {
            out.writeInt(format);
            codec.write(out, value);
        });
        remember(key);
        rows.put(key, value);
        store.commit(new Transaction().put(new Key(table, SHARD, key), bytes));
        return true;
    }

    public boolean remove(String key) {
        if (!rows.containsKey(key)) {
            return false;
        }
        remember(key);
        rows.remove(key);
        store.commit(new Transaction().remove(new Key(table, SHARD, key)));
        return true;
    }

    private void remember(String key) {
        V before = rows.get(key);
        store.onRollback(() -> {
            if (before == null) {
                rows.remove(key);
            } else {
                rows.put(key, before);
            }
        });
    }
}
