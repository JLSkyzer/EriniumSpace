package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.api.damage.DamageRequest;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * What a {@link CollisionRule} does about a meeting. Everything in it is done together, or nothing is; what one of the
 * things cannot do (a region does not move) is skipped, and the rest is done.
 *
 * <p>It counts from the very moment of the meeting: a thing that bounces has already gone back when the answer comes, and
 * what it meets on its new way is told next. In this order: the trips that stop, the things attached, the velocities, the
 * bounce, the hits, the things removed. It may name other things than the two that met; those are changed now, where they
 * are.
 *
 * <p>When one of the two has changed its way since they met ({@code CollisionEvent.late()}), the answer leaves its way alone:
 * its trip, what it is attached to and its velocity stay as they are, and nothing bounces. The rest is done.
 */
public final class CollisionResponse {
    private static final CollisionResponse PASS = builder().build();

    private final OptionalDouble restitution;
    private final Map<Ref, Vec3d> velocities;
    private final Map<Ref, Ref> attached;
    private final Set<Ref> interrupted;
    private final List<DamageRequest> damages;
    private final Set<Ref> removed;

    private CollisionResponse(Builder from) {
        this.restitution = from.restitution;
        this.velocities = Collections.unmodifiableMap(new LinkedHashMap<>(from.velocities));
        this.attached = Collections.unmodifiableMap(new LinkedHashMap<>(from.attached));
        this.interrupted = Collections.unmodifiableSet(new LinkedHashSet<>(from.interrupted));
        this.damages = List.copyOf(from.damages);
        this.removed = Collections.unmodifiableSet(new LinkedHashSet<>(from.removed));
    }

    /** {@return the answer that does nothing: they go through each other, and no other rule is asked} */
    public static CollisionResponse pass() {
        return PASS;
    }

    /**
     * {@return a bounce, computed by the engine} See {@link Builder#bounce}.
     *
     * @param restitution what is left of the speed of approach: zero for two things that stay together, one to lose
     *                    nothing, more to add some
     * @throws IllegalArgumentException if it is negative or not finite
     */
    public static CollisionResponse bounce(double restitution) {
        return builder().bounce(restitution).build();
    }

    /** {@return a builder of an answer that does nothing yet} */
    public static Builder builder() {
        return new Builder();
    }

    /** {@return what is left of the speed of approach if they bounce, empty if they do not} */
    public OptionalDouble restitution() {
        return restitution;
    }

    /** {@return the velocity each of these things takes} */
    public Map<Ref, Vec3d> velocities() {
        return velocities;
    }

    /** {@return the things that attach themselves, and to what} */
    public Map<Ref, Ref> attached() {
        return attached;
    }

    /** {@return the vessels whose trip stops there} */
    public Set<Ref> interrupted() {
        return interrupted;
    }

    /** {@return the hits that follow, in the order they are applied} */
    public List<DamageRequest> damages() {
        return damages;
    }

    /** {@return the things that disappear} */
    public Set<Ref> removed() {
        return removed;
    }

    /** Makes a {@link CollisionResponse}. */
    public static final class Builder {
        private OptionalDouble restitution = OptionalDouble.empty();
        private final Map<Ref, Vec3d> velocities = new LinkedHashMap<>();
        private final Map<Ref, Ref> attached = new LinkedHashMap<>();
        private final Set<Ref> interrupted = new LinkedHashSet<>();
        private final List<DamageRequest> damages = new ArrayList<>();
        private final Set<Ref> removed = new LinkedHashSet<>();

        private Builder() {
        }

        /**
         * Makes the two things bounce on each other, each according to its mass: what {@code PhysicalProfile} says, or
         * the one AxionEngine gives for a craft. What cannot move sends everything back, whatever its mass: a body, a
         * region, a zone, a vessel that is parked or landed, that its mod drives, or whose body is not loaded. When the mass
         * of a thing that can move is not known, nothing bounces: give the velocities yourself. A vessel on a trip stops it,
         * and an object that has a mass comes off what it is attached to: give no mass to one that must stay. Ignored for a
         * meeting seen by AxionEngine, which has already made the two craft bounce.
         *
         * <p>If one of the two has changed its way since they met ({@code CollisionEvent.late()}), neither bounces.
         *
         * @param restitution what is left of the speed of approach, finite, zero or more
         * @return this builder
         * @throws IllegalArgumentException if it is negative or not finite
         */
        public Builder bounce(double restitution) {
            if (!(restitution >= 0) || restitution == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("a restitution must be finite, zero or more: " + restitution);
            }
            this.restitution = OptionalDouble.of(restitution);
            return this;
        }

        /**
         * Gives a velocity to a thing, as {@link SpatialService#setVelocity} does.
         *
         * @param ref      a vessel or an object
         * @param velocity in metres per second of universe time, in the axes of the system
         * @return this builder
         * @throws IllegalArgumentException if the velocity is not finite
         */
        public Builder velocity(Ref ref, Vec3d velocity) {
            if (!velocity.isFinite()) {
                throw new IllegalArgumentException("a velocity must be finite: " + velocity);
            }
            velocities.put(Objects.requireNonNull(ref, "ref"), velocity);
            return this;
        }

        /**
         * Attaches a thing to another, where it touched it: it follows it from then on, and turns with it.
         *
         * @param ref an object, or a vessel that is free or on a trip
         * @param to  what it attaches itself to, anything that has a place
         * @return this builder
         */
        public Builder attach(Ref ref, Ref to) {
            attached.put(Objects.requireNonNull(ref, "ref"), Objects.requireNonNull(to, "to"));
            return this;
        }

        /**
         * Stops the trip of a vessel: it stays free where the meeting took place.
         *
         * @param ref a vessel; one that is not on a trip is left alone
         * @return this builder
         */
        public Builder interrupt(Ref ref) {
            interrupted.add(Objects.requireNonNull(ref, "ref"));
            return this;
        }

        /**
         * Hits a thing, as {@code IntegrityService.damage} does: the rules and the events of a hit follow, its destruction
         * too. Nothing hurts by itself: {@code CollisionEvent.energy()} says how strong the meeting was, and
         * {@code DamageRequest.Builder.joules} takes it as it is. A thing that has no points is not hurt.
         *
         * @param hit the hit, on one of the two things or on any other; several add up
         * @return this builder
         */
        public Builder damage(DamageRequest hit) {
            damages.add(Objects.requireNonNull(hit, "hit"));
            return this;
        }

        /**
         * Removes a thing. The events of its removal are sent, and a mod may refuse it.
         *
         * @param ref a vessel, an object, a region or a zone; a body is left alone
         * @return this builder
         */
        public Builder remove(Ref ref) {
            removed.add(Objects.requireNonNull(ref, "ref"));
            return this;
        }

        /** {@return the answer} */
        public CollisionResponse build() {
            return new CollisionResponse(this);
        }
    }
}
