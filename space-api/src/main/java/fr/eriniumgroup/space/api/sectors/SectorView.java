package fr.eriniumgroup.space.api.sectors;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;

/** A sector at a given moment. After a change, ask the service again. */
public interface SectorView {

    /** {@return which sector} */
    SectorKey key();

    /** {@return the edge of the cube, in metres} */
    int size();

    /** {@return where it is in its life} */
    SectorState state();

    /** {@return whether someone is near, or a hold keeps it awake} */
    default boolean active() {
        return state() == SectorState.ACTIVE;
    }

    /** {@return the {@link SectorFiller}s that filled it, those of missing mods included} */
    Set<Id> filledBy();

    /**
     * {@return the free objects its fillers put there and that still exist} They may have gone elsewhere since. For what
     * is in this place now, whatever its origin, search with {@code SpatialService}.
     */
    List<UUID> objects();

    /**
     * {@return whether something other than its filler changed one of these objects} That is its place, law of motion,
     * data, owner, lifetime, or removing it. Following its law or reaching the end of its lifetime does not count. A touched
     * sector is never taken back.
     */
    boolean touched();

    /** {@return the time of the universe when it was last active, now if it is; empty if nothing ever filled it} */
    OptionalDouble lastActivity();
}
