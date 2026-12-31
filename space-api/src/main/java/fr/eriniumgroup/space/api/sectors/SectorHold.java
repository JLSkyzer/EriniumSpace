package fr.eriniumgroup.space.api.sectors;

import fr.eriniumgroup.space.core.motion.Ref;

/**
 * Keeps the sectors around a thing active while nobody is there, and has them filled as if someone were. It follows the
 * thing when it moves. Server thread only.
 *
 * <p>It lives in memory: take it again when the server starts. It closes by itself when its thing is gone, and when the
 * storage batch it was taken in is abandoned.
 */
public interface SectorHold extends AutoCloseable {

    /** {@return what it follows} */
    Ref around();

    /** {@return how far it reaches, in metres} */
    double radius();

    /** {@return the rank at which its sectors are filled} */
    SectorPriority priority();

    /** {@return whether it still holds anything} */
    boolean isOpen();

    /**
     * Lets go, for good: abandoning the storage batch in progress does not bring it back. The second time does nothing.
     */
    @Override
    void close();
}
