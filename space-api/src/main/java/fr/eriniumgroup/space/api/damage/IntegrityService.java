package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Optional;

/**
 * The points of things, and what takes them or gives them back. Server thread only.
 *
 * <p>Only what is not intact is written, and what comes back by itself is never written nor sent: it is computed from the
 * universe time. Every change belongs to the batch of writes of the caller, if there is one.
 */
public interface IntegrityService {

    /**
     * {@return the points of a thing now, empty if it does not exist or has none} The health of the parts its components stand
     * for ({@link IntegrityLayout.Builder#axionPart}) is read again first, once a tick at most. What that breaks is told and
     * judged within a tick, never inside this call.
     *
     * @param thing any thing
     */
    Optional<Integrity> of(Ref thing);

    /**
     * Hits a thing. In this order: the {@link DamageRule}s, {@code damage.multiplier}, {@link SpaceDamageEvent}, the points
     * taken from the components (see {@link DamageRequest} for which), {@link ComponentBrokenEvent}, the
     * {@link DestructionRule}s, {@link SpaceDestructionEvent}, the destruction and its debris, in one go, then
     * {@link SpaceDestroyedEvent}. Inside a batch of writes, as for the hits of a meeting, {@link ComponentBrokenEvent} and
     * {@link SpaceDestroyedEvent} both wait for the end of the batch: the first one then comes after the destruction.
     *
     * <p>May be called from any of those rules and listeners. {@link ComponentBrokenEvent} and {@link SpaceDestroyedEvent} are
     * told one after the other, in the order of the facts: for a hit given by a listener of one of them, they come once every
     * listener has heard the current one, so after that hit has returned. A chain built on them may be of any length. One hit
     * sets off {@code damage.maxChain} others at most, and {@code damage.maxDepth} go on inside one another.
     *
     * <p>If a mod stops the destruction half way (a refused removal), it is given up as if it had been cancelled: the crew and
     * the body of a vessel have not moved.
     *
     * <p>The hit of a meteor is the only one given to the craft itself, for the components that stand for its parts: what they
     * lose is then known later, and the report does not count it. Any other hit sets the health of those parts.
     *
     * @param request the hit
     * @return what became of it; never an exception for a thing that does not exist, has no points or is going away
     */
    DamageReport damage(DamageRequest request);

    /**
     * Gives points back to a component, up to its maximum. It does not raise a wreck: {@code VesselService.repair} does,
     * and gives back all their points to its vital components that had none left.
     *
     * @param thing     the thing
     * @param component the name of the component
     * @param points    the points to give back, finite, zero or more
     * @return the points it took; zero if the thing has no such component
     * @throws IllegalArgumentException if the points are negative or not finite
     */
    double repair(Ref thing, String component, double points);

    /**
     * Sets the points of a component. No rule, no event, and no destruction even at zero: the question is asked at the next
     * hit.
     *
     * @param thing     the thing
     * @param component the name of the component
     * @param points    its points, zero or more; more than its maximum counts as its maximum
     * @return false if the thing has no such component
     * @throws IllegalArgumentException if the points are negative or not a number
     */
    boolean set(Ref thing, String component, double points);

    /**
     * Makes a thing intact again. It also drops what cannot be read of it, if its data is damaged or comes from a newer
     * engine: that is the only way, short of removing the thing.
     *
     * @param thing the thing
     * @return false if the thing has no points
     */
    boolean reset(Ref thing);
}
