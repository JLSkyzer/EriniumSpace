package fr.eriniumgroup.space.core.universe;

import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * L'univers à un instant, véhicules, objets, régions et lieux compris. Une référence qui revient sur elle-même n'a pas
 * de pose, au lieu de boucler.
 */
public final class SpaceContext implements MotionContext {

    /** Ce que le cœur des astres ne sait pas placer seul. */
    public interface Places {
        Optional<Pose> ref(Ref ref, MotionContext context);

        Optional<Pose> destination(Destination destination, MotionContext context);
    }

    private final Universe universe;
    private final double time;
    private final Places places;
    private final Set<Object> resolving;
    /** Les places déjà calculées, nulle quand rien n'est gardé. */
    private final Map<Ref, Optional<Pose>> placed;
    /** Une boucle a été coupée : ce qui en dépend ne vaut que vu de là où l'on est entré. */
    private boolean cut;

    public SpaceContext(Universe universe, double time, Places places) {
        this(universe, time, places, new HashSet<>(), null);
    }

    private SpaceContext(Universe universe, double time, Places places, Set<Object> resolving,
            Map<Ref, Optional<Pose>> placed) {
        this.universe = Objects.requireNonNull(universe, "universe");
        this.time = time;
        this.places = Objects.requireNonNull(places, "places");
        this.resolving = resolving;
        this.placed = placed;
    }

    /**
     * Le même, qui ne place chaque chose qu'une fois : mille objets autour d'une station ne calculent pas mille fois où
     * elle est. À ne garder que le temps d'une question, puisque rien ne lui dit qu'une chose a changé de place.
     */
    public SpaceContext remembering() {
        return new SpaceContext(universe, time, places, resolving, new HashMap<>());
    }

    @Override
    public double time() {
        return time;
    }

    @Override
    public MotionContext at(double other) {
        return new SpaceContext(universe, other, places, resolving, null);
    }

    @Override
    public Optional<Pose> poseOf(Ref ref) {
        if (placed == null) {
            return place(ref);
        }
        Optional<Pose> known = placed.get(ref);
        if (known != null) {
            return known;
        }
        if (resolving.isEmpty()) {
            cut = false;
        }
        Optional<Pose> pose = place(ref);
        if (resolving.isEmpty() || !cut) {
            placed.put(ref, pose);
        }
        return pose;
    }

    private Optional<Pose> place(Ref ref) {
        if (ref.kind().equals(Ref.BODY) || ref.kind().equals(Ref.SYSTEM)) {
            return universe.poseOf(ref, time);
        }
        return once(ref, () -> places.ref(ref, this));
    }

    @Override
    public Optional<Pose> poseOf(Destination destination) {
        return once(destination, () -> places.destination(destination, this));
    }

    private Optional<Pose> once(Object key, Supplier<Optional<Pose>> answer) {
        if (!resolving.add(key)) {
            cut = true;
            return Optional.empty();
        }
        try {
            return answer.get();
        } finally {
            resolving.remove(key);
        }
    }
}
