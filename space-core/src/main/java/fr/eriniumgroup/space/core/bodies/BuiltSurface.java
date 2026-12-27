package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.Optional;
import java.util.OptionalLong;

record BuiltSurface(Id id, Id dimension, Box box, int arrivalX, int arrivalZ, int entryY, int exitY,
        Optional<Id> template, OptionalLong seed, Optional<LawRef> clock, Optional<LawRef> weather,
        Optional<Id> provider, boolean keepLoaded) implements Surface {
}
