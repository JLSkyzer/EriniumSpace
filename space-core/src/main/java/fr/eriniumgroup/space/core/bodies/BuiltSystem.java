package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

record BuiltSystem(Id id, Label name, GalacticPos position, Map<Id, String> components) implements StarSystem {
    @Override
    public Set<Id> componentKeys() {
        return components.keySet();
    }

    @Override
    public Optional<String> component(Id key) {
        return Optional.ofNullable(components.get(key));
    }
}
