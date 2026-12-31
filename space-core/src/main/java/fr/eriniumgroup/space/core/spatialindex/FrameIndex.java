package fr.eriniumgroup.space.core.spatialindex;

import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
import fr.eriniumgroup.space.core.spatial.SpatialIndexFactory;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Un arbre de boîtes par repère. Un repère qui est lui-même rangé l'est, dans l'arbre de celui qui le porte, avec un
 * rayon agrandi de tout ce qu'il porte : une recherche qui ne touche pas cette boule ne descend pas, et ne demande même
 * pas où il est. Un repère qui bouge n'écrit rien.
 */
public final class FrameIndex implements SpatialIndex {
    public static final SpatialIndexFactory FACTORY =
            new BuiltInFactory(SpatialIndexFactory.FRAMES, FrameIndex::new);

    private final Map<Ref, Entry> entries = new HashMap<>();
    private final Map<Ref, Group> groups = new HashMap<>();
    /** Les repères qui portent des choses sans être rangés : chaque recherche demande où ils sont. */
    private final Set<Ref> loose = new LinkedHashSet<>();

    /** Ce que porte un repère. */
    private static final class Group {
        private final BoxTree tree = new BoxTree();
        /** De combien le rayon de ce repère est agrandi chez celui qui le porte : au moins la portée de l'arbre. */
        private double told;
    }

    @Override
    public void put(Entry entry) {
        Ref ref = entry.ref();
        Ref frame = entry.frame();
        Entry before = entries.put(ref, entry);
        loose.remove(ref);
        Group group = groups.get(frame);
        if (group == null) {
            group = new Group();
            groups.put(frame, group);
            loosen(frame);
        }
        Group own = groups.get(ref);
        if (own != null) {
            own.told = own.tree.reach();
        }
        group.tree.put(ref, entry.local(), entry.radius() + (own == null ? 0 : own.told));
        settle(frame);
        if (before != null && !before.frame().equals(frame)) {
            leave(before);
        }
    }

    @Override
    public boolean remove(Ref ref) {
        Entry entry = entries.remove(ref);
        if (entry == null) {
            return false;
        }
        if (groups.containsKey(ref)) {
            loosen(ref);
        }
        leave(entry);
        return true;
    }

    @Override
    public void clear() {
        entries.clear();
        groups.clear();
        loose.clear();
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
        // Une file et non des appels imbriqués : les repères se portent les uns les autres sans limite de profondeur.
        Deque<Ref> waiting = new ArrayDeque<>(loose);
        Ref system = Ref.system(search.system());
        if (!entries.containsKey(system)) {
            waiting.add(system);
        }
        while (!waiting.isEmpty()) {
            Ref frame = waiting.remove();
            Group group = groups.get(frame);
            Optional<Search.Probe> seen = group == null ? Optional.empty() : search.from(frames.pose(frame));
            if (seen.isEmpty()) {
                continue;
            }
            Search.Probe probe = seen.get();
            group.tree.search(probe, ref -> {
                Entry entry = entries.get(ref);
                if (probe.touches(entry.local(), entry.radius())) {
                    found.accept(ref);
                }
                Group own = groups.get(ref);
                if (own != null && probe.mayTouchWithin(entry.local(), entry.radius() + own.told)) {
                    waiting.add(ref);
                }
            });
        }
    }

    /** Note qu'un repère n'est pas rangé. L'origine d'un système n'a pas à l'être : une recherche connaît la sienne. */
    private void loosen(Ref frame) {
        if (!entries.containsKey(frame) && !frame.kind().equals(Ref.SYSTEM)) {
            loose.add(frame);
        }
    }

    /** Retire une chose de l'arbre où elle était. */
    private void leave(Entry entry) {
        Ref frame = entry.frame();
        Group group = groups.get(frame);
        group.tree.remove(entry.ref());
        settle(frame);
        if (group.tree.isEmpty()) {
            groups.remove(frame);
            loose.remove(frame);
        }
    }

    /**
     * Remonte de repère en repère tant que ce qu'il porte dépasse le rayon annoncé, ou n'en remplit plus la moitié.
     * Entre les deux, rien n'est récrit : une chose qui va et vient ne dérange pas toute la chaîne.
     */
    private void settle(Ref from) {
        Ref frame = from;
        for (int steps = 0;; steps++) {
            Entry entry = entries.get(frame);
            Group own = groups.get(frame);
            if (entry == null || own == null) {
                return;
            }
            double needed = own.tree.reach();
            if (needed <= own.told && needed >= own.told / 2) {
                return;
            }
            // Plus d'étages que de repères : ils se portent en rond, et chaque tour agrandirait le précédent sans fin.
            own.told = steps > groups.size() ? Double.POSITIVE_INFINITY : needed;
            groups.get(entry.frame()).tree.put(frame, entry.local(), entry.radius() + own.told);
            frame = entry.frame();
        }
    }
}
