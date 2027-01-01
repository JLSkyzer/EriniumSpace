package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.motion.Ref;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What became of a hit.
 *
 * @param target      what was hit
 * @param status      how it ended
 * @param requested   the points asked for, once an energy is turned into points
 * @param retained    what the rules and {@code damage.multiplier} made of them
 * @param components  the components it reached, in the order they were served; empty if the hit was not applied
 * @param destruction what was decided for the thing and done, if this very hit called for it; empty if it was cancelled or
 *                    given up
 */
public record DamageReport(Ref target, Status status, double requested, double retained, List<Component> components,
        Optional<Destruction> destruction) {

    /** How a hit ended. */
    public enum Status {
        /**
         * The hit was applied, even if nothing was left of it, and the thing is still there. {@link DamageReport#destruction}
         * is then empty, or says {@code KEEP}: a region with no point left stays where it is.
         */
        APPLIED,
        /**
         * Nothing was done: a listener cancelled it, {@code damage.enabled} is false there, or a limit was reached:
         * {@code damage.maxChain} hits set off by one, or {@code damage.maxDepth} inside one another. The log says which.
         */
        CANCELLED,
        /** The thing has no points: no mod gave it any, or those written by a newer engine cannot be read. */
        NO_INTEGRITY,
        /** There is no such thing, or no longer: a rule or a listener removed it before the hit was applied. */
        UNKNOWN_TARGET,
        /**
         * The thing was removed or is a wreck now: by this hit, {@link DamageReport#destruction} then says how, or by what a
         * rule or a listener did once its points were taken. Also the answer to a hit received while the thing is being
         * destroyed: nothing is then done.
         */
        DESTROYED
    }

    /**
     * What a component took.
     *
     * @param name   its name
     * @param dealt  the points it lost; zero for one that was hit but had none left
     * @param left   the points it has left
     * @param broken true if it had some and has none left
     */
    public record Component(String name, double dealt, double left, boolean broken) {
    }

    /**
     * Copies the components.
     *
     * @param target      what was hit
     * @param status      how it ended
     * @param requested   the points asked for
     * @param retained    what the rules made of them
     * @param components  the components it reached
     * @param destruction what was done of the thing
     */
    public DamageReport {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(status, "status");
        components = List.copyOf(components);
        Objects.requireNonNull(destruction, "destruction");
    }

    /** {@return the points the components lost, all together} */
    public double dealt() {
        return components.stream().mapToDouble(Component::dealt).sum();
    }

    /**
     * {@return what a component took, empty if the hit did not reach it}
     *
     * @param name its name
     */
    public Optional<Component> component(String name) {
        return components.stream().filter(component -> component.name().equals(name)).findFirst();
    }
}
