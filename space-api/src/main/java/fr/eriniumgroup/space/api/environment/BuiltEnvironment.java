package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

record BuiltEnvironment(double gravity, double pressure, Map<Id, Double> composition, double temperature,
        double radiation, Map<Id, Double> values) implements Environment {
    @Override
    public OptionalDouble value(Id key) {
        Double value = values.get(key);
        return value == null ? OptionalDouble.empty() : OptionalDouble.of(value);
    }

    @Override
    public Set<Id> valueKeys() {
        return values.keySet();
    }
}
