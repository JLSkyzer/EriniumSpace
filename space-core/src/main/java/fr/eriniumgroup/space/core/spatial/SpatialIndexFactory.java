package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.Id;

/**
 * Makes the index the engine searches with. A mod that has a better way of keeping its things writes a
 * {@link SpatialIndex} and declares it here; the settings of the server name the one in use.
 */
public interface SpatialIndexFactory {

    /**
     * The index of the engine: one tree of boxes per frame. A search only goes down into the frames it touches, and a
     * frame that moves costs no write.
     */
    Id FRAMES = new Id("eriniumspace", "frames");

    /** The plainest index of the engine: it looks at every thing. Right for a few, and to check another index. */
    Id LINEAR = new Id("eriniumspace", "linear");

    /** {@return the identifier the settings name it by} */
    Id id();

    /** {@return a new, empty index} */
    SpatialIndex create();
}
