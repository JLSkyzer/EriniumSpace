package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;

/**
 * A hit that is asked for.
 *
 * <pre>{@code
 * space.integrity().damage(DamageRequest.builder(ship.ref(), MY_LASER).points(40).component("engine").build());
 * }</pre>
 *
 * <p><b>Where the points go.</b> First to the components that absorb this kind, in the order they are declared; then the
 * rest to the component this request names, and what is more than it has left is lost. Without a name, or with one the thing
 * does not have, the rest goes to the first component that is not broken, and what it cannot take goes to the next one. A
 * component that absorbs only other kinds is never hit by this one, unless it is named. A {@link DamageRule} can change all
 * of it, and the {@link DamageReport} says where each point went.
 */
public final class DamageRequest {
    /**
     * The kind of the hit of a meteor. Its {@link #data} names the meteor: {@code Meteor}, its {@code UUID}.
     */
    public static final Id METEOR = new Id("eriniumspace", "meteor");
    /**
     * The kind told for what a craft has lost by itself, in AxionEngine: a crash, a shot. Nothing asks for such a hit: it is
     * only found in what follows, {@link ComponentBrokenEvent} and the destruction, when a component stands for a part (see
     * {@link IntegrityLayout.Builder#axionPart}).
     */
    public static final Id PARTS = new Id("eriniumspace", "parts");

    private final Ref target;
    private final Id kind;
    private final OptionalDouble points;
    private final OptionalDouble joules;
    private final String component;
    private final Ref source;
    private final Entity author;
    private final SpacePos impact;
    private final CompoundTag data;

    private DamageRequest(Builder from) {
        this.target = from.target;
        this.kind = from.kind;
        this.points = from.points;
        this.joules = from.joules;
        this.component = from.component;
        this.source = from.source;
        this.author = from.author;
        this.impact = from.impact;
        this.data = from.data.copy();
    }

    /**
     * {@return a builder of a hit} It still needs points or an energy.
     *
     * @param target what is hit
     * @param kind   the kind of damage: any identifier; the engine itself only gives {@link #METEOR} and {@link #PARTS}
     */
    public static Builder builder(Ref target, Id kind) {
        return new Builder(target, kind);
    }

    /** {@return what is hit} */
    public Ref target() {
        return target;
    }

    /** {@return the kind of damage} */
    public Id kind() {
        return kind;
    }

    /** {@return the points asked for, empty when an energy was given instead} */
    public OptionalDouble points() {
        return points;
    }

    /** {@return the energy of the hit in joules, turned into points by {@code damage.pointsPerMegajoule}; empty when points were given} */
    public OptionalDouble joules() {
        return joules;
    }

    /** {@return the component aimed at, if one is} */
    public Optional<String> component() {
        return Optional.ofNullable(component);
    }

    /** {@return the thing of space that hits, if there is one} */
    public Optional<Ref> source() {
        return Optional.ofNullable(source);
    }

    /** {@return the player or the creature behind the hit, if there is one} */
    public Optional<Entity> author() {
        return Optional.ofNullable(author);
    }

    /** {@return where it was hit, if that is known} */
    public Optional<SpacePos> impact() {
        return Optional.ofNullable(impact);
    }

    /** {@return what the mod that hits wants to tell the rules and the listeners; a copy} */
    public CompoundTag data() {
        return data.copy();
    }

    /** Makes a {@link DamageRequest}. */
    public static final class Builder {
        private final Ref target;
        private final Id kind;
        private OptionalDouble points = OptionalDouble.empty();
        private OptionalDouble joules = OptionalDouble.empty();
        private String component;
        private Ref source;
        private Entity author;
        private SpacePos impact;
        private CompoundTag data = new CompoundTag();

        private Builder(Ref target, Id kind) {
            this.target = Objects.requireNonNull(target, "target");
            this.kind = Objects.requireNonNull(kind, "kind");
        }

        private static OptionalDouble amount(double value) {
            if (!(value >= 0) || value == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("a hit must be finite, zero or more: " + value);
            }
            return OptionalDouble.of(value);
        }

        /**
         * Says how strong the hit is, in points. It replaces an energy.
         *
         * @param points finite, zero or more
         * @return this builder
         * @throws IllegalArgumentException if it is negative or not finite
         */
        public Builder points(double points) {
            this.points = amount(points);
            this.joules = OptionalDouble.empty();
            return this;
        }

        /**
         * Says how strong the hit is, by its energy; that of a {@code CollisionEvent} for instance. It replaces points.
         *
         * @param joules finite, zero or more
         * @return this builder
         * @throws IllegalArgumentException if it is negative or not finite
         */
        public Builder joules(double joules) {
            this.joules = amount(joules);
            this.points = OptionalDouble.empty();
            return this;
        }

        /**
         * Aims at a component. Those that absorb this kind of damage still take it first.
         *
         * @param name its name
         * @return this builder
         */
        public Builder component(String name) {
            this.component = Objects.requireNonNull(name, "name");
            return this;
        }

        /**
         * Says which thing of space hits.
         *
         * @param source a vessel, an object, a body...
         * @return this builder
         */
        public Builder source(Ref source) {
            this.source = Objects.requireNonNull(source, "source");
            return this;
        }

        /**
         * Says who is behind the hit.
         *
         * @param author a player or a creature
         * @return this builder
         */
        public Builder author(Entity author) {
            this.author = Objects.requireNonNull(author, "author");
            return this;
        }

        /**
         * Says where the thing is hit.
         *
         * @param impact the place, in space
         * @return this builder
         */
        public Builder impact(SpacePos impact) {
            this.impact = Objects.requireNonNull(impact, "impact");
            return this;
        }

        /**
         * Gives anything else to the rules and the listeners. The engine does not read it.
         *
         * @param data any data
         * @return this builder
         */
        public Builder data(CompoundTag data) {
            this.data = data.copy();
            return this;
        }

        /**
         * {@return the request}
         *
         * @throws IllegalArgumentException if it has neither points nor an energy
         */
        public DamageRequest build() {
            if (points.isEmpty() && joules.isEmpty()) {
                throw new IllegalArgumentException("a hit needs points or an energy");
            }
            return new DamageRequest(this);
        }
    }
}
