package fr.eriniumgroup.space.core.weather;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.internal.Rows;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Records;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The storms mods have added over the laws, and their save (table {@code solar_boosts}): a running storm survives a
 * restart. Each ends by itself at its time, or is called off. Overlapping boosts do not add up: the strongest one counts.
 * A boost may carry a name; a name holds one boost per star. Like the other registries, changes belong to the caller's
 * transaction, and an abandoned batch leaves the memory as it was.
 */
public final class BoostLedger {
    private static final int FORMAT = 2;

    /**
     * A running boost.
     *
     * @param source its name, {@code null} for none
     * @param amount the activity it brings, above 0
     * @param until  the second it ends at
     */
    public record Boost(Id source, double amount, long until) {
    }

    private static final Comparator<Boost> STRONGEST_FIRST = Comparator.comparingDouble(Boost::amount).reversed();

    private final Rows<List<Boost>> rows;

    /**
     * Reads the written boosts back.
     *
     * @param store the store
     */
    public BoostLedger(Records store) {
        this.rows = new Rows<>(store, "solar_boosts", FORMAT, 1, new Rows.Codec<>() {
            @Override
            public void write(DataOutputStream out, List<Boost> boosts) throws IOException {
                out.writeInt(boosts.size());
                for (Boost boost : boosts) {
                    out.writeDouble(boost.amount());
                    out.writeLong(boost.until());
                    out.writeBoolean(boost.source() != null);
                    if (boost.source() != null) {
                        Wire.id(out, boost.source());
                    }
                }
            }

            @Override
            public List<Boost> read(String key, DataInputStream in) throws IOException {
                return read(key, in, FORMAT);
            }

            @Override
            public List<Boost> read(String key, DataInputStream in, int found) throws IOException {
                int count = in.readInt();
                if (count < 0 || count > in.available()) {
                    throw new IOException("impossible number of boosts " + count);
                }
                List<Boost> boosts = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    double amount = in.readDouble();
                    long until = in.readLong();
                    Id source = found > 1 && in.readBoolean() ? Wire.id(in) : null;
                    if (!possible(amount)) {
                        throw new IOException("not a boost: " + amount);
                    }
                    boosts.add(new Boost(source, amount, until));
                }
                return List.copyOf(boosts);
            }
        });
    }

    private static boolean possible(double amount) {
        return amount > 0 && amount < Double.POSITIVE_INFINITY;
    }

    /** {@return what could not be read, one line per record} */
    public List<Notice> problems() {
        return rows.problems();
    }

    private static void check(double amount, long now, long until) {
        if (!possible(amount)) {
            throw new IllegalArgumentException("a boost adds activity: " + amount);
        }
        if (until <= now) {
            throw new IllegalArgumentException("a boost ends after it starts");
        }
    }

    /**
     * Adds a boost without a name, and forgets the ones of this star that are over or that this one covers.
     *
     * @param star   the star
     * @param amount the activity it brings, above 0
     * @param now    the time of the universe, in seconds
     * @param until  when it ends, after {@code now}
     * @return false if the record of this star cannot be read: nothing is changed
     * @throws IllegalArgumentException if the amount is not above 0 or the end not after now
     */
    public boolean add(Id star, double amount, long now, long until) {
        check(amount, now, until);
        List<Boost> kept = new ArrayList<>();
        for (Boost boost : running(star, now)) {
            if (boost.source() == null) {
                if (boost.amount() >= amount && boost.until() >= until) {
                    // The new one says nothing more than this one.
                    return true;
                }
                // Never stronger than the new one for as long as it lasts: it says nothing more.
                if (boost.amount() <= amount && boost.until() <= until) {
                    continue;
                }
            }
            kept.add(boost);
        }
        kept.add(new Boost(null, amount, until));
        return write(star, kept);
    }

    /**
     * Puts the boost of a name in place of the one it had on this star.
     *
     * @param star   the star
     * @param source the name
     * @param amount the activity it brings, above 0
     * @param now    the time of the universe, in seconds
     * @param until  when it ends, after {@code now}
     * @return false if the record of this star cannot be read: nothing is changed
     */
    public boolean put(Id star, Id source, double amount, long now, long until) {
        Objects.requireNonNull(source, "source");
        check(amount, now, until);
        List<Boost> kept = new ArrayList<>(running(star, now));
        kept.removeIf(boost -> source.equals(boost.source()));
        kept.add(new Boost(source, amount, until));
        return write(star, kept);
    }

    /** {@return true if the running boost of this name was removed} */
    public boolean cancel(Id star, Id source, long now) {
        Objects.requireNonNull(source, "source");
        List<Boost> kept = new ArrayList<>(running(star, now));
        if (!kept.removeIf(boost -> source.equals(boost.source()))) {
            return false;
        }
        return write(star, kept);
    }

    /** {@return true if running boosts were removed; every boost of the star goes} */
    public boolean calm(Id star, long now) {
        boolean running = !running(star, now).isEmpty();
        rows.remove(star.toString());
        return running;
    }

    private boolean write(Id star, List<Boost> boosts) {
        boosts.sort(STRONGEST_FIRST);
        return rows.put(star.toString(), List.copyOf(boosts));
    }

    /** {@return the boosts of this star still running at this time, the strongest first} */
    public List<Boost> running(Id star, long now) {
        return rows.get(star.toString()).orElse(List.of()).stream().filter(boost -> boost.until() > now).toList();
    }

    /**
     * {@return the strongest boost of this star still running at this time, 0 for none}
     *
     * @param star the star
     * @param now  the time of the universe, in seconds
     */
    public double strongest(Id star, long now) {
        double strongest = 0;
        for (Boost boost : running(star, now)) {
            strongest = Math.max(strongest, boost.amount());
        }
        return strongest;
    }
}
