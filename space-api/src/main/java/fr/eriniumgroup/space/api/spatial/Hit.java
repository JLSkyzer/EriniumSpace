package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Ref;

/** One thing a search found, as it was when the search was made. */
public interface Hit {

    /** {@return the thing} */
    Ref ref();

    /**
     * {@return where: how far the ray or the segment has gone when it first touches the thing; for the other searches, the
     * position of the thing}
     */
    SpacePos position();

    /**
     * {@return how far, in metres: from the centre of the search to the surface of the thing, or along the ray or the
     * segment, from its start to the place where it touches} Zero when the search starts inside the thing.
     */
    double distance();
}
