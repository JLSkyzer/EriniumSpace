package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Set;

/**
 * A question that lasts: what comes near this thing, and what leaves. The answers are {@code ProximityEvent}s. Made by
 * {@link SpatialService#watch}, on the server thread only.
 *
 * <p>It is never saved: ask again after a restart. It closes by itself when its thing no longer exists.
 *
 * <p>While it is open around a free object that a {@code SectorFiller} made, the sector of that object is never taken back
 * ({@code sectors.reclaimUntouchedHours}), as with a {@code SectorHold}.
 */
public interface ProximityWatch extends AutoCloseable {

    /** {@return the thing around which it looks} */
    Ref around();

    /** {@return the distance asked for, in metres} */
    double radius();

    /** {@return the kinds of things it looks for, or the layers of a mod} */
    Set<Id> kinds();

    /** {@return false once closed, by someone or because its thing is gone} */
    boolean isOpen();

    /** Stops looking. Nothing is sent for what was near. Closing twice does nothing. */
    @Override
    void close();
}
