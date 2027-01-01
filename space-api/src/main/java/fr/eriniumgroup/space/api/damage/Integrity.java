package fr.eriniumgroup.space.api.damage;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The points of a thing at one moment. It does not change afterwards: ask again for what a component has taken back since.
 *
 * @param time       when, in seconds of universe time
 * @param components the components its layout declares, in that order
 */
public record Integrity(double time, List<Component> components) {

    /**
     * One component at that moment.
     *
     * @param name         its name
     * @param points       its points, from zero to its maximum
     * @param max          its points when it is intact
     * @param vital        true if it is vital
     * @param perSecond    the points it takes back per second of universe time, zero for none
     * @param delaySeconds how long it must not be hit before it takes any back
     * @param lastHit      when it was last hit, in seconds of universe time; empty if it has not been since it was intact
     */
    public record Component(String name, double points, double max, boolean vital, double perSecond, double delaySeconds,
            OptionalDouble lastHit) {

        /**
         * Checks that nothing is missing.
         *
         * @param name         its name
         * @param points       its points
         * @param max          its points when it is intact
         * @param vital        true if it is vital
         * @param perSecond    the points it takes back per second
         * @param delaySeconds how long it waits after a hit
         * @param lastHit      when it was last hit
         */
        public Component {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(lastHit, "lastHit");
        }

        /** {@return true if it has no point left} */
        public boolean broken() {
            return points <= 0;
        }
    }

    /**
     * Copies the components.
     *
     * @param time       when, in seconds of universe time
     * @param components the components
     */
    public Integrity {
        components = List.copyOf(components);
    }

    /**
     * {@return a component, empty if the thing does not have it}
     *
     * @param name its name
     */
    public Optional<Component> component(String name) {
        return components.stream().filter(component -> component.name().equals(name)).findFirst();
    }

    /** {@return true if it has vital components and none of them has any point left} */
    public boolean destroyed() {
        return components.stream().anyMatch(Component::vital)
                && components.stream().filter(Component::vital).allMatch(Component::broken);
    }
}
