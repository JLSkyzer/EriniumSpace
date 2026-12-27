package fr.eriniumgroup.space.core.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * What the layers of a chain say about a place, value by value: what nobody said stays {@code NaN} (or absent). A layer
 * writes into it; not shareable between threads.
 */
public final class EnvironmentField {
    private double gravity = Double.NaN;
    private double pressure = Double.NaN;
    private double temperature = Double.NaN;
    private double radiation = Double.NaN;
    /** {@code null} when nobody said what the air is made of; empty says it is made of nothing. */
    private Map<Id, Double> composition;
    private final Map<Id, Double> values = new LinkedHashMap<>();

    /** A field about which nothing is said. */
    public EnvironmentField() {
    }

    /** {@return the gravity in m/s²} */
    public double gravity() {
        return gravity;
    }

    /**
     * {@return this field}
     *
     * @param value the gravity in m/s²
     */
    public EnvironmentField gravity(double value) {
        gravity = value;
        return this;
    }

    /** {@return the pressure in kilopascals} */
    public double pressure() {
        return pressure;
    }

    /**
     * {@return this field}
     *
     * @param value the pressure in kilopascals
     */
    public EnvironmentField pressure(double value) {
        pressure = value;
        return this;
    }

    /** {@return the temperature in kelvins} */
    public double temperature() {
        return temperature;
    }

    /**
     * {@return this field}
     *
     * @param value the temperature in kelvins
     */
    public EnvironmentField temperature(double value) {
        temperature = value;
        return this;
    }

    /** {@return the radiation in sieverts per hour} */
    public double radiation() {
        return radiation;
    }

    /**
     * {@return this field}
     *
     * @param value the radiation in sieverts per hour
     */
    public EnvironmentField radiation(double value) {
        radiation = value;
        return this;
    }

    /** {@return the share of each gas, empty when nobody said what the air is made of} */
    public Optional<Map<Id, Double>> composition() {
        return Optional.ofNullable(composition);
    }

    /**
     * {@return this field} The whole composition is replaced.
     *
     * @param value the share of each gas, copied; {@code null} to say nothing
     */
    public EnvironmentField composition(Map<Id, Double> value) {
        composition = value == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(value));
        return this;
    }

    /**
     * {@return a quantity of a mod, empty when nobody said it}
     *
     * @param key its identifier
     */
    public OptionalDouble value(Id key) {
        Double value = values.get(key);
        return value == null ? OptionalDouble.empty() : OptionalDouble.of(value);
    }

    /**
     * {@return this field}
     *
     * @param key   a quantity of a mod
     * @param value its value
     */
    public EnvironmentField value(Id key, double value) {
        values.put(Objects.requireNonNull(key, "key"), value);
        return this;
    }

    /** {@return the quantities of mods that were said} */
    public Set<Id> valueKeys() {
        return Collections.unmodifiableSet(values.keySet());
    }

    /** {@return an independent copy} */
    public EnvironmentField copy() {
        EnvironmentField copy = new EnvironmentField();
        copy.gravity = gravity;
        copy.pressure = pressure;
        copy.temperature = temperature;
        copy.radiation = radiation;
        copy.composition = composition;
        copy.values.putAll(values);
        return copy;
    }

    /**
     * {@return a new field: what {@code over} says, and this field where it says nothing} Neither is changed.
     *
     * @param over the field that wins
     */
    public EnvironmentField merge(EnvironmentField over) {
        EnvironmentField merged = copy();
        merged.gravity = Double.isNaN(over.gravity) ? gravity : over.gravity;
        merged.pressure = Double.isNaN(over.pressure) ? pressure : over.pressure;
        merged.temperature = Double.isNaN(over.temperature) ? temperature : over.temperature;
        merged.radiation = Double.isNaN(over.radiation) ? radiation : over.radiation;
        merged.composition = over.composition == null ? composition : over.composition;
        over.values.forEach((key, value) -> {
            if (!Double.isNaN(value)) {
                merged.values.put(key, value);
            }
        });
        return merged;
    }

    /**
     * {@return a copy without what cannot be: values that are not finite, a negative pressure, temperature or radiation,
     * and a composition with a share outside 0 to 1} They count as not said. A negative gravity is kept: it pushes
     * upwards.
     */
    public EnvironmentField finite() {
        EnvironmentField clean = copy();
        clean.gravity = Double.isFinite(gravity) ? gravity : Double.NaN;
        clean.pressure = possible(pressure);
        clean.temperature = possible(temperature);
        clean.radiation = possible(radiation);
        if (composition != null && !composition.values().stream().allMatch(share -> share >= 0 && share <= 1)) {
            clean.composition = null;
        }
        clean.values.values().removeIf(value -> !Double.isFinite(value));
        return clean;
    }

    private static double possible(double value) {
        return value >= 0 && Double.isFinite(value) ? value : Double.NaN;
    }
}
