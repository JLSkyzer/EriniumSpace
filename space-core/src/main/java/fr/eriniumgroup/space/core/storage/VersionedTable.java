package fr.eriniumgroup.space.core.storage;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Une table dont chaque valeur porte la version sous laquelle elle a été écrite. Une valeur plus ancienne est convertie
 * à sa première lecture ; une valeur plus récente, ou que la conversion n'a pas su lire, reste telle quelle et ne se
 * remplace pas.
 */
public final class VersionedTable {
    private static final int SHARDS = 64;

    /** Convertit une valeur d'une version plus ancienne ; si elle lève, la valeur est gardée. */
    @FunctionalInterface
    public interface Upgrade {
        byte[] apply(String key, byte[] value, int fromVersion);
    }

    /** La valeur en place vient d'une version plus récente, ou d'une version qu'on n'a pas su convertir. */
    public static final class NewerDataException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        NewerDataException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final Records records;
    private final String table;
    private final int version;
    private final Upgrade upgrade;

    public VersionedTable(Records records, String table, int version, Upgrade upgrade) {
        this.records = Objects.requireNonNull(records, "records");
        this.table = Objects.requireNonNull(table, "table");
        this.version = version;
        this.upgrade = Objects.requireNonNull(upgrade, "upgrade");
    }

    public Optional<byte[]> get(String key) {
        return records.get(key(key)).map(saved -> current(key, saved));
    }

    public void put(String key, byte[] value) {
        records.get(key(key)).ifPresent(saved -> current(key, saved));
        records.commit(new Transaction().put(key(key), tagged(value)));
    }

    public void remove(String key) {
        Optional<byte[]> saved = records.get(key(key));
        if (saved.isPresent()) {
            current(key, saved.get());
            records.commit(new Transaction().remove(key(key)));
        }
    }

    public Set<String> keys() {
        Set<String> keys = new LinkedHashSet<>();
        for (String shard : records.shards(table)) {
            keys.addAll(records.readShard(table, shard).keySet());
        }
        return keys;
    }

    /** La valeur à la version courante, convertie et réécrite au besoin. */
    private byte[] current(String key, byte[] saved) {
        int written = ByteBuffer.wrap(saved).getInt();
        byte[] value = Arrays.copyOfRange(saved, Integer.BYTES, saved.length);
        if (written == version) {
            return value;
        }
        if (written > version) {
            throw new NewerDataException(table + " / " + key + " was written by version " + written
                    + ", this one is " + version, null);
        }
        byte[] converted;
        try {
            converted = Objects.requireNonNull(upgrade.apply(key, value, written), "upgraded value");
        } catch (RuntimeException e) {
            throw new NewerDataException(table + " / " + key + " could not be converted from version " + written, e);
        }
        records.commit(new Transaction().put(key(key), tagged(converted)));
        return converted;
    }

    private byte[] tagged(byte[] value) {
        return ByteBuffer.allocate(Integer.BYTES + value.length).putInt(version).put(value).array();
    }

    private Key key(String key) {
        return new Key(table, Integer.toString(Math.floorMod(key.hashCode(), SHARDS)), key);
    }
}
