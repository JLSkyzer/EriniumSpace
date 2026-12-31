package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Searches in space: bodies, vessels, free objects, regions with a place in space, and zones that are not tied to a
 * world. Server thread only.
 *
 * <p><b>An answer is exact and of this very moment.</b> It is judged on the real shape of each thing
 * ({@link PhysicalProfile#shape}, or the radius its type gives, or a point) at the place {@code SpaceService.poseOf}
 * gives now, a craft moved a line above included. What has no place now (the mod of its law of motion is missing, its
 * frame is gone) is not found. A vessel landed in a world is at the centre of its body. What a world holds is not in
 * space: a zone tied to a world is found by {@code ZoneService}, not here.
 *
 * <p><b>It hides nothing.</b> This is a service of the server, which knows everything: a search does not look at who
 * may see what. Before telling a player what was found, ask who may know it; nothing here reaches a client by itself.
 *
 * <p><b>It costs nothing until it is used.</b> The first search sorts everything once; from then on the engine keeps it
 * sorted. The settings {@code spatial.index} and {@code spatial.refreshTicks} say how.
 *
 * <p><b>Your code during a search.</b> Filters are called one thing at a time, from the nearest to the furthest, on a
 * list made beforehand: a filter may search again, move things or remove them. What it removes is left out of the
 * answer. A filter that throws refuses the thing, and is logged. On the other hand, no search can be made while the
 * engine is asking where things are and what they are made of: inside {@code physics}, a {@link PhysicalProfileRule},
 * a law of motion or a {@code SpatialIndex}, a search throws {@link IllegalStateException}.
 */
public interface SpatialService {

    /**
     * {@return the first thing a ray meets}
     *
     * @param from        where the ray starts
     * @param direction   which way it goes, in the axes of the system; its length does not count
     * @param maxDistance how far it goes in metres, infinite for no limit
     * @param filter      what it may meet; it goes through the rest
     * @throws IllegalArgumentException if the direction is zero or not finite, or if the distance is negative or not a
     *                                  number
     */
    Optional<Hit> raycast(SpacePos from, Vec3d direction, double maxDistance, Predicate<Ref> filter);

    /**
     * {@return everything that a ball touches, from the nearest to the furthest}
     *
     * @param centre the centre of the ball
     * @param radius its radius in metres, infinite for the whole system
     * @param filter what is wanted
     * @throws IllegalArgumentException if the radius is negative or not a number
     */
    Collection<Ref> within(SpacePos centre, double radius, Predicate<Ref> filter);

    /**
     * {@return what a search finds, from the nearest to the furthest} At the same distance, in the order of the kinds
     * and of the keys, so that the same search gives the same list.
     *
     * @param query the search
     */
    List<Hit> find(SpatialQuery query);

    /**
     * {@return the nearest thing, by its surface}
     *
     * @param centre from where
     * @param max    how far to look in metres, infinite for the whole system
     * @param filter what is wanted; to leave out the one that asks, {@code ref -> !ref.equals(mine)}
     * @throws IllegalArgumentException if the distance is negative or not a number
     */
    Optional<Hit> nearest(SpacePos centre, double max, Predicate<Ref> filter);

    /**
     * {@return the distance between the surfaces of two things in metres, zero when they touch} Empty when they are in
     * two systems, or when one has no place now.
     *
     * @param one   the first thing
     * @param other the second thing
     */
    OptionalDouble distance(Ref one, Ref other);

    /**
     * {@return true if something stands between two places} A line that only grazes a ball, or ends on its surface, is
     * not blocked: an antenna on the ground sees its zenith and not what is below its horizon. A point hides nothing.
     * Between two systems nothing blocks.
     *
     * @param from     one end of the line
     * @param to       the other end; the order does not matter
     * @param blockers what may block it. The things at the two ends are asked too: leave them out here
     */
    boolean blocked(SpacePos from, SpacePos to, Predicate<Ref> blockers);

    /**
     * {@return the body of a thing: what its type says, then what the rules change} {@link PhysicalProfile#NONE} for
     * what does not exist or says nothing. The shape is empty when nobody gave one: searches then use the radius the
     * type gives, or a point.
     *
     * @param ref the thing
     */
    PhysicalProfile profile(Ref ref);

    /**
     * Asks again for the profile of a thing. The engine does it by itself whenever the thing is written (its data, its
     * owner, its anchor); call this when the answer of your {@code physics} or of your rule depends on something else.
     *
     * @param ref the thing; one that does not exist is ignored
     */
    void refresh(Ref ref);

    /**
     * Gives a velocity to a thing, from where it is now. A vessel that is free and an object then follow what the pull of
     * the body that dominates there makes of it ({@code OrbitFit}): an orbit, an open path, or a straight line. The body
     * of a craft in flight takes it, in its world.
     *
     * <p>Nothing is done, and the answer is false, for what cannot move by itself: a body, a region, a zone; a vessel
     * that is parked, landed, on a trip ({@code VesselService.abort} first), driven by a mod or in a state of a mod; a
     * craft in flight whose body is not loaded, or while the time of the universe is stopped; and what does not exist or
     * has no place now. The reason is in the debug log.
     *
     * @param ref      a vessel or an object
     * @param velocity in metres per second of universe time, in the axes of the system: that of {@code poseOf}
     * @return true if the thing has this velocity now
     * @throws IllegalArgumentException if the velocity is not finite
     */
    boolean setVelocity(Ref ref, Vec3d velocity);

    /**
     * Watches what comes near a thing, and what leaves: a {@code ProximityEvent} each time, until the watch is closed.
     * It does the same as {@link PhysicalProfile#proximityRadius} for a mod that did not make the thing, or only wants to
     * know for a while. Several watches around the same thing are told apart by {@code ProximityEvent.watch}.
     *
     * <p>In memory only: ask again after a restart. Asked for in a batch of writes that is given up, it is closed.
     *
     * @param around the thing, of any kind that has a place in space
     * @param radius from how far an approach counts, between the surfaces, in metres
     * @param kinds  the kinds of things whose approach counts ({@code Ref.VESSEL}...), or layers of a mod
     * @return what stops it
     * @throws IllegalArgumentException if the thing does not exist, or if the distance is negative or not finite
     */
    ProximityWatch watch(Ref around, double radius, Set<Id> kinds);
}
