package fr.eriniumgroup.space.core.doses;

import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * The radiation dose each subject (player or vessel) has received, in sieverts, and its save (table {@code doses}). Like
 * the other registries, changes belong to the caller's transaction; if the batch is abandoned, the memory goes back to
 * what it was.
 *
 * <p>A record that cannot be read, or was written by a newer engine, is reported by {@link #problems()} and <b>never
 * rewritten</b>: the dose of that subject is not counted until an engine that can read it takes it back.
 */
public final class DoseLedger {
    private static final String TABLE = "doses";
    private static final String SHARD = "all";
    private static final int VERSION = 1;
    private static final double SECONDS_PER_HOUR = 3600;

    private final Records store;
    private final Map<UUID, Double> doses = new TreeMap<>();
    /** The subjects whose record cannot be read: they are left alone. */
    private final Set<UUID> kept = new TreeSet<>();
    private final List<Notice> problems = new ArrayList<>();

    /**
     * Reads the written doses back.
     *
     * @param store the store
     */
    public DoseLedger(Records store) {
        this.store = store;
        for (String shard : store.shards(TABLE)) {
            store.readShard(TABLE, shard).forEach(this::load);
        }
    }

    private void load(String name, byte[] bytes) {
        UUID subject = null;
        try {
            subject = UUID.fromString(name);
            Blob record = Wire.read(bytes, Wire::data);
            if (record.version() > VERSION) {
                keep(subject, name, Notice.of("data.dose.newer", "was written by a newer version (%1$s)", record.version()));
                return;
            }
            if (record.version() != VERSION) {
                keep(subject, name, Notice.of("data.dose.format", "has an unknown format %1$s", record.version()));
                return;
            }
            double dose = Wire.read(record.bytes(), in -> in.readDouble());
            if (!(dose >= 0) || !Double.isFinite(dose)) {
                keep(subject, name, Notice.of("data.dose.value", "is not a dose: %1$s", dose));
                return;
            }
            doses.put(subject, dose);
        } catch (IOException | RuntimeException e) {
            keep(subject, name, Notice.of("data.dose.unreadable", "is unreadable: %1$s", e.getMessage()));
        }
    }

    private void keep(UUID subject, String name, Notice why) {
        if (subject != null) {
            kept.add(subject);
        }
        problems.add(Notice.of("data.dose", "radiation dose %1$s %2$s, it is kept as it is", name, why));
    }

    /** {@return what could not be read, one line per record} */
    public List<Notice> problems() {
        return List.copyOf(problems);
    }

    /**
     * {@return the dose of this subject in sieverts, zero if it has none (or if it cannot be read)}
     *
     * @param subject the player or the vessel
     */
    public double dose(UUID subject) {
        return doses.getOrDefault(subject, 0.0);
    }

    /**
     * Adds to the dose of a subject.
     *
     * @param subject  the player or the vessel
     * @param sieverts what it received
     * @return false if its record cannot be read: nothing is counted nor written
     * @throws IllegalArgumentException if the value is negative or not a finite number
     */
    public boolean add(UUID subject, double sieverts) {
        if (!(sieverts >= 0) || !Double.isFinite(sieverts)) {
            throw new IllegalArgumentException("not a dose: " + sieverts);
        }
        if (kept.contains(subject)) {
            return false;
        }
        if (sieverts > 0) {
            double total = Math.min(Double.MAX_VALUE, dose(subject) + sieverts);
            Transaction write = new Transaction().put(key(subject), encode(total));
            remember(subject);
            doses.put(subject, total);
            store.commit(write);
        }
        return true;
    }

    /**
     * Replaces the dose of a subject; zero forgets it.
     *
     * @param subject  the player or the vessel
     * @param sieverts its new dose
     * @return false if its record cannot be read: nothing is changed
     * @throws IllegalArgumentException if the value is negative or not a finite number
     */
    public boolean set(UUID subject, double sieverts) {
        if (!(sieverts >= 0) || !Double.isFinite(sieverts)) {
            throw new IllegalArgumentException("not a dose: " + sieverts);
        }
        if (kept.contains(subject)) {
            return false;
        }
        if (sieverts == dose(subject)) {
            return true;
        }
        Transaction write = new Transaction();
        remember(subject);
        if (sieverts > 0) {
            doses.put(subject, sieverts);
            write.put(key(subject), encode(sieverts));
        } else {
            doses.remove(subject);
            write.remove(key(subject));
        }
        store.commit(write);
        return true;
    }

    /**
     * Makes every dose decay by that much per hour; a dose that reaches zero is forgotten.
     *
     * @param perHour the sieverts lost per hour; zero, negative or not a number: nothing
     * @param seconds the time elapsed, in seconds; zero or less: nothing
     */
    public void decay(double perHour, long seconds) {
        if (!(perHour > 0) || seconds <= 0) {
            return;
        }
        double lost = perHour * (seconds / SECONDS_PER_HOUR);
        Transaction write = new Transaction();
        boolean changed = false;
        for (Map.Entry<UUID, Double> entry : List.copyOf(doses.entrySet())) {
            UUID subject = entry.getKey();
            double before = entry.getValue();
            double after = before - lost;
            if (after == before) {
                continue;
            }
            remember(subject);
            if (after > 0) {
                doses.put(subject, after);
                write.put(key(subject), encode(after));
            } else {
                doses.remove(subject);
                write.remove(key(subject));
            }
            changed = true;
        }
        if (changed) {
            store.commit(write);
        }
    }

    /** If the current batch is abandoned, this dose goes back to what it is now. */
    private void remember(UUID subject) {
        Double before = doses.get(subject);
        store.onRollback(() -> {
            if (before == null) {
                doses.remove(subject);
            } else {
                doses.put(subject, before);
            }
        });
    }

    private static Key key(UUID subject) {
        return new Key(TABLE, SHARD, subject.toString());
    }

    private static byte[] encode(double dose) {
        return Wire.bytes(out -> Wire.data(out, new Blob(VERSION, Wire.bytes(value -> value.writeDouble(dose)))));
    }
}
