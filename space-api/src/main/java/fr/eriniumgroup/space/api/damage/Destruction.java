package fr.eriniumgroup.space.api.damage;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What becomes of a destroyed thing, and what it leaves. Both are done together, or nothing is.
 *
 * @param fate   what becomes of it
 * @param debris what it leaves, at most {@code damage.maxDebris} of them
 */
public record Destruction(Fate fate, List<Debris> debris) {

    /** What becomes of a destroyed thing. */
    public enum Fate {
        /** It stays, with its components at zero: only {@link SpaceDestructionEvent} says it. Each new hit asks again. */
        KEEP,
        /** A vessel becomes a wreck, see {@code VesselService.wreck}. Anything else stays. */
        WRECK,
        /** It is removed, as its service would do it. A body stays. */
        REMOVE
    }

    /** It stays, and leaves nothing. */
    public static final Destruction KEEP = new Destruction(Fate.KEEP, List.of());
    /** A vessel becomes a wreck, and leaves nothing else. */
    public static final Destruction WRECK = new Destruction(Fate.WRECK, List.of());
    /** It is removed, and leaves nothing. */
    public static final Destruction REMOVE = new Destruction(Fate.REMOVE, List.of());

    /**
     * Copies the debris.
     *
     * @param fate   what becomes of it
     * @param debris what it leaves
     */
    public Destruction {
        Objects.requireNonNull(fate, "fate");
        debris = List.copyOf(debris);
    }

    /**
     * {@return the same, leaving these debris too}
     *
     * @param more the debris
     */
    public Destruction leaving(Debris... more) {
        return leaving(List.of(more));
    }

    /**
     * {@return the same, leaving these debris too}
     *
     * @param more the debris
     */
    public Destruction leaving(List<Debris> more) {
        List<Debris> all = new ArrayList<>(debris);
        all.addAll(more);
        return new Destruction(fate, all);
    }
}
