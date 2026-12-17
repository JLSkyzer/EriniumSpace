package fr.eriniumgroup.space.core.universe;

import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.HashSet;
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

    public SpaceContext(Universe universe, double time, Places places) {
        this(universe, time, places, new HashSet<>());
    }

    private SpaceContext(Universe universe, double time, Places places, Set<Object> resolving) {
        this.universe = Objects.requireNonNull(universe, "universe");
        this.time = time;
        this.places = Objects.requireNonNull(places, "places");
        this.resolving = resolving;
    }

    @Override
    public double time() {
        return time;
    }

    @Override
    public MotionContext at(double other) {
        return new SpaceContext(universe, other, places, resolving);
    }

    @Override
    public Optional<Pose> poseOf(Ref ref) {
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
            return Optional.empty();
        }
        try {
            return answer.get();
        } finally {
            resolving.remove(key);
        }
    }
}
