package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.Id;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The components that keep a thing together, and how many points each has. Given by the {@code PhysicalProfile} of a thing;
 * one that has none cannot be hurt.
 *
 * <pre>{@code
 * IntegrityLayout.builder()
 *         .component("shield", 200).absorbsFirst().regenerates(10, 5)
 *         .component("hull", 500).vital()
 *         .component("engine", 80)
 *         .build();
 * }</pre>
 *
 * <p>The engine gives no meaning to the names. What others would call a shield is a component that absorbs first and takes
 * its points back; an armour is a {@link DamageRule}.
 *
 * <p>Changing a layout loses nothing, and counts from the moment the engine learns of it: the points a component has then
 * are kept, as the same share of its maximum if that changes, and come back at the new rate from there. What came back before
 * is not counted again. The engine learns of it when the thing is written, or when a mod calls
 * {@code SpatialService.refresh}, and looks at every damaged thing once when the server starts. A component that is no longer
 * declared has no effect and takes nothing back, but finds the points it had if it comes back.
 */
public final class IntegrityLayout {

    /**
     * One component.
     *
     * @param name         its name, unique in the layout
     * @param max          its points when it is intact
     * @param vital        true if the thing is destroyed once this one and all the other vital ones have none left
     * @param perSecond    the points it takes back per second of universe time, zero for none
     * @param delaySeconds how long it must not be hit before it takes any back, in seconds of universe time
     * @param absorbs      true if it takes the points of a hit before the others
     * @param absorbed     the kinds of damage it absorbs; empty: all of them
     * @param axionPart    the part of the craft of AxionEngine it stands for, if it stands for one
     */
    public record Component(String name, double max, boolean vital, double perSecond, double delaySeconds, boolean absorbs,
            Set<Id> absorbed, Optional<String> axionPart) {

        /**
         * Checks the values.
         *
         * @param name         its name, unique in the layout
         * @param max          its points when it is intact
         * @param vital        true if it is vital
         * @param perSecond    the points it takes back per second
         * @param delaySeconds how long it waits after a hit
         * @param absorbs      true if it takes the points of a hit first
         * @param absorbed     the kinds of damage it absorbs; empty: all of them
         * @param axionPart    the part of the craft of AxionEngine it stands for, if any
         * @throws IllegalArgumentException if the name is empty, the maximum not above zero, or a number not finite or
         *                                  negative
         */
        public Component {
            if (name.isBlank()) {
                throw new IllegalArgumentException("a component needs a name");
            }
            if (!(max > 0) || max == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("the points of " + name + " must be finite and above zero: " + max);
            }
            check(name, perSecond);
            check(name, delaySeconds);
            absorbed = Set.copyOf(absorbed);
            Objects.requireNonNull(axionPart, "axionPart");
        }

        private static void check(String name, double value) {
            if (!(value >= 0) || value == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("the regeneration of " + name + " must be finite, zero or more: " + value);
            }
        }

        /**
         * {@return true if it takes the points of a hit of this kind before the others}
         *
         * @param kind the kind of damage
         */
        public boolean absorbs(Id kind) {
            return absorbs && (absorbed.isEmpty() || absorbed.contains(kind));
        }
    }

    private final Map<String, Component> components;

    private IntegrityLayout(Map<String, Component> components) {
        this.components = new LinkedHashMap<>(components);
    }

    /** {@return a builder without any component} */
    public static Builder builder() {
        return new Builder();
    }

    /** {@return a builder that starts from this layout} */
    public Builder toBuilder() {
        Builder builder = new Builder();
        builder.components.putAll(components);
        return builder;
    }

    /** {@return the components, in the order they were declared: the one in which a hit reaches them} */
    public Collection<Component> components() {
        return List.copyOf(components.values());
    }

    /**
     * {@return a component, empty if it is not declared}
     *
     * @param name its name
     */
    public Optional<Component> component(String name) {
        return Optional.ofNullable(components.get(name));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof IntegrityLayout layout
                && new ArrayList<>(layout.components.values()).equals(new ArrayList<>(components.values()));
    }

    @Override
    public int hashCode() {
        return components.hashCode();
    }

    @Override
    public String toString() {
        return "IntegrityLayout" + components.values();
    }

    /**
     * Makes an {@link IntegrityLayout}. {@link #component} chooses a component; what follows describes that one.
     */
    public static final class Builder {
        private final Map<String, Component> components = new LinkedHashMap<>();
        private Component current;

        private Builder() {
        }

        /**
         * Declares a component, and describes it from there on. One that is already declared keeps its place and all that
         * was said of it, with this maximum: that is how a rule changes the layout of another mod.
         *
         * @param name its name
         * @param max  its points when it is intact, finite and above zero
         * @return this builder
         * @throws IllegalArgumentException if the name is empty, or the maximum not finite and above zero
         */
        public Builder component(String name, double max) {
            Component known = components.get(name);
            return put(known == null ? new Component(name, max, false, 0, 0, false, Set.of(), Optional.empty())
                    : new Component(name, max, known.vital(), known.perSecond(), known.delaySeconds(), known.absorbs(),
                            known.absorbed(), known.axionPart()));
        }

        /**
         * Removes a component.
         *
         * @param name its name; nothing happens if it is not declared
         * @return this builder
         */
        public Builder without(String name) {
            components.remove(name);
            current = null;
            return this;
        }

        /**
         * Makes the component vital: once all the vital ones are at zero, the thing is destroyed, unless a
         * {@link DestructionRule} says otherwise. A thing without any vital component is never destroyed by itself.
         *
         * @return this builder
         * @throws IllegalStateException if no component is chosen
         */
        public Builder vital() {
            Component c = current();
            return put(new Component(c.name(), c.max(), true, c.perSecond(), c.delaySeconds(), c.absorbs(), c.absorbed(),
                    c.axionPart()));
        }

        /**
         * Makes the component take its points back by itself, in universe time: faster when time is sped up, not at all when
         * it is stopped. Nothing is written nor sent for it, whatever the number of things.
         *
         * @param perSecond    the points it takes back per second, finite, zero or more
         * @param delaySeconds how long it must not be hit before, finite, zero or more
         * @return this builder
         * @throws IllegalArgumentException if a number is negative or not finite
         * @throws IllegalStateException    if no component is chosen
         */
        public Builder regenerates(double perSecond, double delaySeconds) {
            Component c = current();
            return put(new Component(c.name(), c.max(), c.vital(), perSecond, delaySeconds, c.absorbs(), c.absorbed(),
                    c.axionPart()));
        }

        /**
         * Makes the component take the points of a hit before all the others, whichever is aimed at. Several do so in the
         * order they are declared. A hit of a kind it does not absorb goes past it, unless it aims at it.
         *
         * @param kinds the kinds of damage it absorbs; none: all of them
         * @return this builder
         * @throws IllegalStateException if no component is chosen
         */
        public Builder absorbsFirst(Id... kinds) {
            Component c = current();
            return put(new Component(c.name(), c.max(), c.vital(), c.perSecond(), c.delaySeconds(), true, Set.of(kinds),
                    c.axionPart()));
        }

        /**
         * Says which part of the craft of AxionEngine this component stands for. While the vessel has a body with that part,
         * the health of the part is the truth: whatever hurts the craft there takes its points, every
         * {@code damage.axion.sampleTicks}, and what the engine takes or gives back is set on the part. The rest of the time,
         * or if the craft has no such part, the component is like any other. {@code damage.axion.link = OFF} ignores it.
         *
         * @param part the name of the part in the definition of the craft
         * @return this builder
         * @throws IllegalStateException if no component is chosen
         */
        public Builder axionPart(String part) {
            Component c = current();
            return put(new Component(c.name(), c.max(), c.vital(), c.perSecond(), c.delaySeconds(), c.absorbs(),
                    c.absorbed(), Optional.of(part)));
        }

        private Component current() {
            if (current == null) {
                throw new IllegalStateException("say which component first");
            }
            return current;
        }

        private Builder put(Component component) {
            components.put(component.name(), component);
            current = component;
            return this;
        }

        /**
         * {@return the layout}
         *
         * @throws IllegalArgumentException if it has no component
         */
        public IntegrityLayout build() {
            if (components.isEmpty()) {
                throw new IllegalArgumentException("a layout needs a component");
            }
            return new IntegrityLayout(components);
        }
    }
}
