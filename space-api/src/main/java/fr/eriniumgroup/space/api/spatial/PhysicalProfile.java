package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.api.damage.IntegrityLayout;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.spatial.SpaceShape;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What a thing is made of, for all that looks at space: its shape, its mass, what it meets, the points that keep it
 * together. The type of the thing says it ({@code physics}), and any mod may change it with a {@link PhysicalProfileRule}.
 *
 * <pre>{@code
 * PhysicalProfile.builder().shape(SpaceShapes.box(new Vec3d(5, 3, 20))).mass(80_000).build();
 * }</pre>
 *
 * <p>All is optional: {@link #NONE} says nothing. A profile never changes; {@link #toBuilder} makes another from it,
 * which is how a rule changes one thing and keeps the rest, what later versions add included.
 *
 * <p>The shape is used by every search of {@link SpatialService}. The layers, what it {@code hits} and the proximity make
 * the engine watch the way of this thing: see {@code CollisionEvent} and {@code ProximityEvent}. A thing that says none of
 * them is watched by nobody, and costs nothing.
 */
public final class PhysicalProfile {
    /** Says nothing: no shape, no mass, meets nothing. */
    public static final PhysicalProfile NONE = new Builder().build();

    private final SpaceShape shape;
    private final double mass;
    private final Set<Id> layers;
    private final Set<Id> hits;
    private final double proximityRadius;
    private final Set<Id> proximityKinds;
    private final IntegrityLayout integrity;

    private PhysicalProfile(Builder from) {
        this.shape = from.shape;
        this.mass = from.mass;
        this.layers = from.layers;
        this.hits = from.hits;
        this.proximityRadius = from.proximityRadius;
        this.proximityKinds = from.proximityKinds;
        this.integrity = from.integrity;
    }

    /** {@return a builder that says nothing yet} */
    public static Builder builder() {
        return new Builder();
    }

    /** {@return a builder that starts from this profile} */
    public Builder toBuilder() {
        Builder builder = new Builder();
        builder.shape = shape;
        builder.mass = mass;
        builder.layers = layers;
        builder.hits = hits;
        builder.proximityRadius = proximityRadius;
        builder.proximityKinds = proximityKinds;
        builder.integrity = integrity;
        return builder;
    }

    /** {@return its shape, in metres around its position; empty when nobody gave one} */
    public Optional<SpaceShape> shape() {
        return Optional.ofNullable(shape);
    }

    /** {@return its mass in kilograms, zero when nobody gave one} */
    public double mass() {
        return mass;
    }

    /**
     * {@return what it is, for the things that meet it} The kind of the thing ({@code Ref.VESSEL}, {@code Ref.BODY}...)
     * is always one of its layers and is not repeated here.
     */
    public Set<Id> layers() {
        return layers;
    }

    /** {@return the layers of the things it meets; empty: none} */
    public Set<Id> hits() {
        return hits;
    }

    /** {@return the distance in metres under which something counts as near, zero for never} */
    public double proximityRadius() {
        return proximityRadius;
    }

    /** {@return the kinds of things, or the layers of a mod, whose approach counts} */
    public Set<Id> proximityKinds() {
        return proximityKinds;
    }

    /** {@return the components that keep it together and their points; empty when nothing can hurt it} */
    public Optional<IntegrityLayout> integrity() {
        return Optional.ofNullable(integrity);
    }

    /** Makes a {@link PhysicalProfile}. */
    public static final class Builder {
        private SpaceShape shape;
        private double mass;
        private Set<Id> layers = Set.of();
        private Set<Id> hits = Set.of();
        private double proximityRadius;
        private Set<Id> proximityKinds = Set.of();
        private IntegrityLayout integrity;

        private Builder() {
        }

        /**
         * Gives the shape. That of a body stays a ball: another is ignored and logged.
         *
         * @param shape the shape, see {@code SpaceShapes}
         * @return this builder
         */
        public Builder shape(SpaceShape shape) {
            this.shape = Objects.requireNonNull(shape, "shape");
            return this;
        }

        /**
         * Gives the mass.
         *
         * @param kilograms the mass, finite, zero or more
         * @return this builder
         * @throws IllegalArgumentException if it is negative or not finite
         */
        public Builder mass(double kilograms) {
            if (!(kilograms >= 0) || kilograms == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("a mass must be finite, zero or more: " + kilograms);
            }
            this.mass = kilograms;
            return this;
        }

        /**
         * Says what the thing is, for the things that meet it, besides its kind.
         *
         * @param layers any identifiers, of any mod; they replace the previous ones
         * @return this builder
         */
        public Builder layers(Id... layers) {
            this.layers = Set.of(layers);
            return this;
        }

        /**
         * Says what the thing meets: each meeting sends a {@code CollisionEvent}. Two things meet when at least one of them
         * has a shape and meets a layer of the other; the other may have none, and is then the ball its type gives, or a
         * point.
         *
         * @param layers kinds ({@code Ref.BODY}, {@code Ref.VESSEL}...) or layers of a mod; they replace the previous
         *               ones
         * @return this builder
         */
        public Builder hits(Id... layers) {
            this.hits = Set.of(layers);
            return this;
        }

        /**
         * Says from how far an approach counts, between the surfaces: each sends a {@code ProximityEvent}.
         *
         * @param radius the distance in metres, finite, zero for never
         * @param kinds  the kinds of things whose approach counts ({@code Ref.VESSEL}...), or layers of a mod
         * @return this builder
         * @throws IllegalArgumentException if the distance is negative or not finite
         */
        public Builder proximity(double radius, Set<Id> kinds) {
            if (!(radius >= 0) || radius == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("a proximity must be finite, zero or more: " + radius);
            }
            this.proximityRadius = radius;
            this.proximityKinds = Set.copyOf(kinds);
            return this;
        }

        /**
         * Gives points to the thing: it can then be hurt, repaired and destroyed, see {@code IntegrityService}. Without them
         * a hit does nothing to it.
         *
         * @param layout its components
         * @return this builder
         */
        public Builder integrity(IntegrityLayout layout) {
            this.integrity = Objects.requireNonNull(layout, "layout");
            return this;
        }

        /**
         * Takes its points away from the thing: nothing can hurt it any more. What was written of it is kept, for the day it
         * has some again.
         *
         * @return this builder
         */
        public Builder withoutIntegrity() {
            this.integrity = null;
            return this;
        }

        /** {@return the profile} */
        public PhysicalProfile build() {
            return new PhysicalProfile(this);
        }
    }
}
