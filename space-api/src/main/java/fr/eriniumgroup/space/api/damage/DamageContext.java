package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A hit on its way through the {@link DamageRule}s. It never changes: each method that changes something makes another one,
 * which is what a rule returns.
 */
public final class DamageContext {
    private final DamageRequest request;
    private final Integrity integrity;
    private final double points;
    private final String component;
    private final boolean absorbed;
    private final Map<String, Double> split;

    private DamageContext(DamageRequest request, Integrity integrity, double points, String component, boolean absorbed,
            Map<String, Double> split) {
        this.request = Objects.requireNonNull(request, "request");
        this.integrity = Objects.requireNonNull(integrity, "integrity");
        this.points = points;
        this.component = component;
        this.absorbed = absorbed;
        this.split = split;
    }

    /**
     * Made by the engine.
     *
     * @param request   the hit as it was asked for
     * @param integrity the points of the thing now
     * @param points    the points of the hit, finite, zero or more
     * @throws IllegalArgumentException if the points are negative or not finite
     */
    public DamageContext(DamageRequest request, Integrity integrity, double points) {
        this(request, integrity, points, request.component().orElse(null), true, Map.of());
        if (!(points >= 0) || points == Double.POSITIVE_INFINITY) {
            throw new IllegalArgumentException("a hit must be finite, zero or more: " + points);
        }
    }

    /** {@return the hit as it was asked for: its kind, its source, its author, its data} */
    public DamageRequest request() {
        return request;
    }

    /** {@return what is hit} */
    public Ref target() {
        return request.target();
    }

    /** {@return the kind of damage} */
    public Id kind() {
        return request.kind();
    }

    /** {@return the points of the thing just before this hit, what a previous rule did included} */
    public Integrity integrity() {
        return integrity;
    }

    /** {@return the points of the hit so far} */
    public double points() {
        return points;
    }

    /** {@return the component aimed at, if one is} */
    public Optional<String> component() {
        return Optional.ofNullable(component);
    }

    /** {@return true if the components that absorb this kind of damage take it first, as they do unless a rule says otherwise} */
    public boolean absorbed() {
        return absorbed;
    }

    /** {@return what each component takes when a rule has said so itself ({@link #split}), empty otherwise} */
    public Map<String, Double> split() {
        return split;
    }

    /**
     * {@return the same hit with other points} If a rule has split it, each component keeps its share.
     *
     * @param points the points; below zero counts as zero
     * @throws IllegalArgumentException if it is not finite
     */
    public DamageContext withPoints(double points) {
        if (!Double.isFinite(points)) {
            throw new IllegalArgumentException("a hit must be finite: " + points);
        }
        double wanted = Math.max(0, points);
        Map<String, Double> shared = new LinkedHashMap<>();
        split.forEach((name, part) -> shared.put(name, this.points > 0 ? part / this.points * wanted : 0));
        return new DamageContext(request, integrity, wanted, component, absorbed, Collections.unmodifiableMap(shared));
    }

    /**
     * {@return the same hit, weaker or stronger}
     *
     * @param factor what its points are multiplied by, zero or more
     * @throws IllegalArgumentException if it is negative or not finite
     */
    public DamageContext scaled(double factor) {
        if (!(factor >= 0) || factor == Double.POSITIVE_INFINITY) {
            throw new IllegalArgumentException("a factor must be finite, zero or more: " + factor);
        }
        return withPoints(Math.min(Double.MAX_VALUE, points * factor));
    }

    /**
     * {@return the same hit, aimed at this component} It forgets a {@link #split}.
     *
     * @param component its name; one the thing does not have counts as none
     */
    public DamageContext towards(String component) {
        return new DamageContext(request, integrity, points, Objects.requireNonNull(component, "component"), absorbed,
                Map.of());
    }

    /** {@return the same hit, aimed at no component} It forgets a {@link #split}. */
    public DamageContext anywhere() {
        return new DamageContext(request, integrity, points, null, absorbed, Map.of());
    }

    /** {@return the same hit, past the components that absorb first: one of them is hit only if it is aimed at} */
    public DamageContext pastAbsorbers() {
        return new DamageContext(request, integrity, points, component, false, split);
    }

    /**
     * {@return the same hit, each component taking what is said here} Nothing absorbs first, and what a component cannot take
     * is lost. The points of the hit become the sum.
     *
     * @param parts the points for each component; those the thing does not have are lost, below zero counts as zero
     * @throws IllegalArgumentException if a number, or the sum, is not finite
     */
    public DamageContext split(Map<String, Double> parts) {
        Map<String, Double> wanted = new LinkedHashMap<>();
        double sum = 0;
        for (Map.Entry<String, Double> part : parts.entrySet()) {
            double value = Math.max(0, part.getValue());
            wanted.put(part.getKey(), value);
            sum += value;
        }
        if (!Double.isFinite(sum)) {
            throw new IllegalArgumentException("a hit must be finite: " + parts);
        }
        return new DamageContext(request, integrity, sum, component, absorbed, Collections.unmodifiableMap(wanted));
    }

    /**
     * {@return the same hit, on a thing whose points have changed since} Used by the engine between two rules.
     *
     * @param now the points of the thing now
     */
    public DamageContext on(Integrity now) {
        return new DamageContext(request, now, points, component, absorbed, split);
    }

    @Override
    public String toString() {
        return points + " points of " + kind() + " on " + target();
    }
}
