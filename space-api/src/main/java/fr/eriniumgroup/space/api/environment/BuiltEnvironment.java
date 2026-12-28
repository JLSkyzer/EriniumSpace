package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;

/** {@code said} : les grandeurs du moteur qui sont dites ; celles des mods le sont dès qu'elles ont une valeur. */
record BuiltEnvironment(double gravity, double pressure, Map<Id, Double> composition, double temperature,
        double radiation, Map<Id, Double> values, Set<Id> said) implements Environment {
    @Override
    public OptionalDouble value(Id key) {
        Double value = values.get(key);
        return value == null ? OptionalDouble.empty() : OptionalDouble.of(value);
    }

    @Override
    public Set<Id> valueKeys() {
        return values.keySet();
    }

    @Override
    public boolean says(Id quantity) {
        return said.contains(quantity) || values.containsKey(quantity);
    }

    /** Les valeurs seules : ce qui est dit n'en fait pas d'autres conditions. */
    @Override
    public boolean equals(Object other) {
        return other instanceof BuiltEnvironment built && Double.compare(gravity, built.gravity) == 0
                && Double.compare(pressure, built.pressure) == 0 && composition.equals(built.composition)
                && Double.compare(temperature, built.temperature) == 0
                && Double.compare(radiation, built.radiation) == 0 && values.equals(built.values);
    }

    @Override
    public int hashCode() {
        return Objects.hash(gravity, pressure, composition, temperature, radiation, values);
    }
}
