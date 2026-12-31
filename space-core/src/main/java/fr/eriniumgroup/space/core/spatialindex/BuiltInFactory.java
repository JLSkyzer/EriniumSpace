package fr.eriniumgroup.space.core.spatialindex;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
import fr.eriniumgroup.space.core.spatial.SpatialIndexFactory;
import java.util.function.Supplier;

/** Un index du moteur, sous son nom. */
record BuiltInFactory(Id id, Supplier<SpatialIndex> maker) implements SpatialIndexFactory {
    @Override
    public SpatialIndex create() {
        return maker.get();
    }

    @Override
    public String toString() {
        return id.toString();
    }
}
