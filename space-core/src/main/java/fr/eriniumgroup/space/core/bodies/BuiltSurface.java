package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;

record BuiltSurface(Id id, Id dimension, Box box, int arrivalX, int arrivalZ, int entryY, int exitY)
        implements Surface {
}
