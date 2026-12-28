package fr.eriniumgroup.space.core.weather;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Rows;
import fr.eriniumgroup.space.core.storage.Records;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The storms mods have added over the laws, and their save (table {@code solar_boosts}): a running storm survives a
 * restart. Each ends by itself at its time. Overlapping boosts do not add up: the strongest one counts. Past
 * {@link #MOST} for one star, the weakest are dropped. Like the other registries, changes belong to the caller's transaction, and an abandoned batch leaves the memory as it was.
 */
public final class BoostLedger {
    /** The boosts one star keeps at most; past it, the weakest are dropped. */
    public static final int MOST = 16;
    private static final int FORMAT = 1;

    /** An amount of activity and the second it ends at. */
    private record Boost(double amount, long until) {
    }

    private final Rows<List<Boost>> rows;

    /**
     * Reads the written boosts back.
     *
     * @param store the store
     */
    public BoostLedger(Records store) {
        this.rows = new Rows<>(store, "solar_boosts", FORMAT, new Rows.Codec<>() {
            @Override
            public void write(DataOutputStream out, List<Boost> boosts) throws IOException {
                out.writeInt(boosts.size());
                for (Boost boost : boosts) {
                    out.writeDouble(boost.amount());
                    out.writeLong(boost.until());
                }
            }

            @Override
            public List<Boost> read(String key, DataInputStream in) throws IOException {
                int count = in.readInt();
                if (count < 0 || count > MOST) {
                    throw new IOException("impossible number of boosts " + count);
                }
                List<Boost> boosts = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    Boost boost = new Boost(in.readDouble(), in.readLong());
                    if (!(boost.amount() > 0 && boost.amount() <= 1)) {
                        throw new IOException("not a boost: " + boost.amount());
                    }
                    boosts.add(boost);
                }
                return List.copyOf(boosts);
            }
        });
    }

    /** {@return what could not be read, one line per record} */
    public List<String> problems() {
        return rows.problems();
    }

    /**
     * Adds a boost, and forgets the ones of this star that are over or that this one covers.
     *
     * @param star   the star
     * @param amount the activity it brings, above 0; above 1 counts as 1
     * @param now    the time of the universe, in seconds
     * @param until  when it ends, after {@code now}
     * @return false if the record of this star cannot be read: nothing is changed
     * @throws IllegalArgumentException if the amount is not above 0 or the end not after now
     */
    public boolean add(Id star, double amount, long now, long until) {
        if (!(amount > 0)) {
            throw new IllegalArgumentException("a boost adds activity: " + amount);
        }
        if (until <= now) {
            throw new IllegalArgumentException("a boost ends after it starts");
        }
        Boost added = new Boost(Math.min(amount, 1), until);
        List<Boost> kept = new ArrayList<>();
        for (Boost boost : rows.get(star.toString()).orElse(List.of())) {
            // Over, or never stronger than the new one for as long as it lasts: it says nothing more.
            if (boost.until() > now && !(boost.amount() <= added.amount() && boost.until() <= added.until())) {
                if (boost.amount() >= added.amount() && boost.until() >= added.until()) {
                    // The new one says nothing more than this one.
                    return true;
                }
                kept.add(boost);
            }
        }
        kept.add(added);
        // The strongest first: past the limit, the weakest are dropped.
        kept.sort(Comparator.comparingDouble(Boost::amount).reversed());
        return rows.put(star.toString(), List.copyOf(kept.subList(0, Math.min(kept.size(), MOST))));
    }

    /**
     * {@return the strongest boost of this star still running at this time, 0 for none}
     *
     * @param star the star
     * @param now  the time of the universe, in seconds
     */
    public double strongest(Id star, long now) {
        double strongest = 0;
        for (Boost boost : rows.get(star.toString()).orElse(List.of())) {
            if (boost.until() > now) {
                strongest = Math.max(strongest, boost.amount());
            }
        }
        return strongest;
    }
}
