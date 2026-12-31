package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * A search for {@link SpatialService#find}: where to look, then what is wanted.
 *
 * <pre>{@code
 * spatial.find(SpatialQuery.sphere(here, 10_000).kinds(Set.of(Ref.VESSEL)).except(mine).limit(5));
 * }</pre>
 *
 * <p>A query never changes: each method gives another one. {@code kinds}, {@code types}, {@code filter} and
 * {@code except} narrow it further each time they are called; {@code limit} replaces the previous one.
 */
public final class SpatialQuery {
    private final Area area;
    private final Set<Id> kinds;
    private final Predicate<Id> types;
    private final Predicate<Ref> filter;
    private final Set<Ref> excluded;
    private final int limit;

    private SpatialQuery(Area area, Set<Id> kinds, Predicate<Id> types, Predicate<Ref> filter, Set<Ref> excluded,
            int limit) {
        this.area = area;
        this.kinds = kinds;
        this.types = types;
        this.filter = filter;
        this.excluded = excluded;
        this.limit = limit;
    }

    /** Where a query looks: a ball, a box or a thick segment. */
    public sealed interface Area permits Ball, Box, Segment {
    }

    /**
     * All that is within a distance of a place.
     *
     * @param centre the place
     * @param radius the distance in metres
     */
    public record Ball(SpacePos centre, double radius) implements Area {

        /**
         * Checks the values.
         *
         * @param centre the place
         * @param radius the distance in metres, zero or more, infinite for the whole system
         */
        public Ball {
            Objects.requireNonNull(centre, "centre");
            requireRadius(radius);
        }
    }

    /**
     * A box, turned like a thing.
     *
     * @param pose its centre and its axes; its speeds do not count
     * @param half half its size on each of its axes, in metres
     */
    public record Box(Pose pose, Vec3d half) implements Area {

        /**
         * Checks the values.
         *
         * @param pose its centre and its axes
         * @param half half its size on each of its axes, in metres: finite, zero or more
         */
        public Box {
            Objects.requireNonNull(pose, "pose");
            // Ce que la recherche emploiera : une taille négative ou indéfinie est refusée ici, pas plus tard.
            SpaceShapes.box(half);
        }
    }

    /**
     * All that is within a distance of a segment: what a ball meets when it goes from one place to the other.
     *
     * @param from   the start
     * @param to     the end
     * @param radius the distance in metres, zero for a line
     */
    public record Segment(SpacePos from, SpacePos to, double radius) implements Area {

        /**
         * Checks the values.
         *
         * @param from   the start
         * @param to     the end, in the same system
         * @param radius the distance in metres, zero or more
         */
        public Segment {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            if (!from.system().equals(to.system())) {
                throw new IllegalArgumentException(
                        "a segment stays in one system: " + from.system() + " and " + to.system());
            }
            requireRadius(radius);
        }
    }

    private static void requireRadius(double radius) {
        if (!(radius >= 0)) {
            throw new IllegalArgumentException("a radius must be zero or more: " + radius);
        }
    }

    private static SpatialQuery of(Area area) {
        return new SpatialQuery(area, null, null, ref -> true, Set.of(), 0);
    }

    /**
     * {@return a search for all that a ball touches} Distances are measured from its centre.
     *
     * @param centre the centre
     * @param radius the radius in metres, zero or more, infinite for the whole system
     * @throws IllegalArgumentException if the radius is negative or not a number
     */
    public static SpatialQuery sphere(SpacePos centre, double radius) {
        return of(new Ball(centre, radius));
    }

    /**
     * {@return a search for all that a box touches} Distances are measured from its centre.
     *
     * @param pose its centre and its axes: a craft looks in front of itself with its own pose
     * @param half half its size on each of its axes, in metres
     * @throws IllegalArgumentException if a size is negative or not finite
     */
    public static SpatialQuery box(Pose pose, Vec3d half) {
        return of(new Box(pose, half));
    }

    /**
     * {@return a search for all that a ball touches on its way from a place to another} Distances are measured along the
     * way, from its start.
     *
     * @param from   the start
     * @param to     the end
     * @param radius the radius of the ball in metres, zero for a line
     * @throws IllegalArgumentException if the two places are in two systems, or if the radius is negative or not a
     *                                  number
     */
    public static SpatialQuery segment(SpacePos from, SpacePos to, double radius) {
        return of(new Segment(from, to, radius));
    }

    /**
     * {@return the same search, for these kinds only}
     *
     * @param kinds the kinds: {@link Ref#BODY}, {@link Ref#VESSEL}, {@link Ref#OBJECT}, {@link Ref#REGION},
     *              {@link Ref#ZONE}; all of them when this is never called
     */
    public SpatialQuery kinds(Set<Id> kinds) {
        Set<Id> kept = new HashSet<>(kinds);
        if (this.kinds != null) {
            kept.retainAll(this.kinds);
        }
        return new SpatialQuery(area, Set.copyOf(kept), types, filter, excluded, limit);
    }

    /**
     * {@return the same search, for things of these types only} The type is the one a vessel, an object, a region or a
     * zone was made with. A body has none: this leaves bodies out.
     *
     * @param types the types wanted
     */
    public SpatialQuery types(Predicate<Id> types) {
        Objects.requireNonNull(types, "types");
        Predicate<Id> before = this.types;
        return new SpatialQuery(area, kinds, before == null ? types : type -> before.test(type) && types.test(type),
                filter, excluded, limit);
    }

    /**
     * {@return the same search, for the things this accepts only} Asked last, from the nearest to the furthest, and no
     * more once the limit is reached. See {@link SpatialService} for what it may do.
     *
     * @param filter the things wanted
     */
    public SpatialQuery filter(Predicate<Ref> filter) {
        Objects.requireNonNull(filter, "filter");
        Predicate<Ref> before = this.filter;
        return new SpatialQuery(area, kinds, types, ref -> before.test(ref) && filter.test(ref), excluded, limit);
    }

    /**
     * {@return the same search, without this thing}
     *
     * @param ref the thing to leave out, often the one that asks
     */
    public SpatialQuery except(Ref ref) {
        Set<Ref> more = new HashSet<>(excluded);
        more.add(Objects.requireNonNull(ref, "ref"));
        return new SpatialQuery(area, kinds, types, filter, Set.copyOf(more), limit);
    }

    /**
     * {@return the same search, that stops at the nearest ones}
     *
     * @param limit how many at most, zero for no limit
     * @throws IllegalArgumentException if it is negative
     */
    public SpatialQuery limit(int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("a limit must be zero or more: " + limit);
        }
        return new SpatialQuery(area, kinds, types, filter, excluded, limit);
    }

    /** {@return where it looks} */
    public Area area() {
        return area;
    }

    /** {@return the kinds wanted, empty when all are} */
    public Optional<Set<Id>> kinds() {
        return Optional.ofNullable(kinds);
    }

    /** {@return the types wanted, empty when all are, bodies included} */
    public Optional<Predicate<Id>> types() {
        return Optional.ofNullable(types);
    }

    /** {@return the things wanted} */
    public Predicate<Ref> filter() {
        return filter;
    }

    /** {@return the things left out} */
    public Set<Ref> excluded() {
        return excluded;
    }

    /** {@return how many at most, zero for no limit} */
    public int limit() {
        return limit;
    }
}
