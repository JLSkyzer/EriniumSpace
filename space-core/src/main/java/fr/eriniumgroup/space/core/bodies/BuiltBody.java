package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.motion.Motion;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

record BuiltBody(Id id, Label name, Id type, Optional<Id> parent, Id system, Motion motion, double radius,
        double gravity, double sphereOfInfluence, double rotationPeriod, double luminosity, List<Surface> surfaces,
        Map<Id, String> components) implements Body {
    @Override
    public Set<Id> componentKeys() {
        return components.keySet();
    }

    @Override
    public Optional<String> component(Id key) {
        return Optional.ofNullable(components.get(key));
    }
}
