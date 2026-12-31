package fr.eriniumgroup.space.core.spatialindex;

import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
import fr.eriniumgroup.space.core.spatial.SpatialIndexFactory;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** L'index le plus simple : chaque recherche regarde chaque chose. Sert de référence à l'autre. */
public final class LinearIndex implements SpatialIndex {
    public static final SpatialIndexFactory FACTORY =
            new BuiltInFactory(SpatialIndexFactory.LINEAR, LinearIndex::new);

    private final Map<Ref, Entry> entries = new LinkedHashMap<>();

    @Override
    public void put(Entry entry) {
        entries.put(entry.ref(), entry);
    }

    @Override
    public boolean remove(Ref ref) {
        return entries.remove(ref) != null;
    }

    @Override
    public void clear() {
        entries.clear();
    }

    /** Combien de choses sont rangées. */
    int size() {
        return entries.size();
    }

    @Override
    public void near(SpacePos centre, double radius, Frames frames, Consumer<Ref> found) {
        along(centre, Vec3d.ZERO, radius, frames, found);
    }

    @Override
    public void along(SpacePos from, Vec3d motion, double radius, Frames frames, Consumer<Ref> found) {
        Search search = new Search(from, motion, radius);
        Map<Ref, Optional<Search.Probe>> probes = new HashMap<>();
        for (Entry entry : entries.values()) {
            Optional<Search.Probe> probe = probes.get(entry.frame());
            if (probe == null) {
                probe = search.from(frames.pose(entry.frame()));
                probes.put(entry.frame(), probe);
            }
            if (probe.isPresent() && probe.get().touches(entry.local(), entry.radius())) {
                found.accept(entry.ref());
            }
        }
    }
}
