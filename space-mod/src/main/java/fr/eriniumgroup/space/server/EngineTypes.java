package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.fleet.Flight;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Les lieux et le planificateur que le moteur fournit. */
final class EngineTypes {
    private static final double METRES_PER_LIGHT_YEAR = 9.4607304725808e15;

    private EngineTypes() {
    }

    /** L'univers tel qu'il est : les types ne sont interrogés que lorsqu'un serveur tourne. */
    private static Universe universe() {
        return SpaceServer.get().universe().universe();
    }

    static List<DestinationType> destinations() {
        return List.of(orbit(), surface(),
                referred(Destination.VESSEL, "vessel", Ref::vessel),
                referred(Destination.OBJECT, "object", Ref::object),
                referred(Destination.REGION, "region", Ref::region));
    }

    private static DestinationType type(Id id, Function<String, Optional<Anchor>> anchor,
            Function<String, Label> name) {
        return new DestinationType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public Optional<Anchor> anchor(String key, MotionContext context) {
                return anchor.apply(key);
            }

            @Override
            public Label name(String key) {
                return name.apply(key);
            }
        };
    }

    private static Optional<Body> body(String key) {
        try {
            return universe().body(Id.parse(key));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static DestinationType orbit() {
        return type(Destination.ORBIT, key -> body(key).map(Flight::lowOrbit),
                key -> body(key).map(Body::name).orElseGet(() -> Label.literal(key)));
    }

    private static DestinationType surface() {
        Function<String, Optional<Body>> of = key -> {
            try {
                return new Destination(Destination.SURFACE, key).asSurface()
                        .flatMap(point -> universe().body(point.body())
                                .filter(body -> body.surface(point.surface()).isPresent()));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        };
        // Vue de l'espace, une surface est à l'orbite basse de son astre : la descente est l'entrée d'atmosphère.
        return type(Destination.SURFACE, key -> of.apply(key).map(Flight::lowOrbit),
                key -> of.apply(key).map(Body::name).orElseGet(() -> Label.literal(key)));
    }

    /** Rejoindre quelque chose qui bouge : le lieu le suit. */
    private static DestinationType referred(Id id, String word, Function<UUID, Ref> ref) {
        return type(id, key -> {
            try {
                return Optional.of(new Anchor(ref.apply(UUID.fromString(key)), Motion.still()));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }, key -> Label.translatable("destination.eriniumspace." + word));
    }

    static TrajectoryPlanner direct() {
        return new TrajectoryPlanner() {
            @Override
            public Id id() {
                return DIRECT;
            }

            @Override
            public Plan plan(Vessel vessel, Pose from, Destination to, MotionContext context) {
                return Plan.of(Flight.duration(from.position(),
                        time -> context.at(time).poseOf(to).map(Pose::position), EngineTypes::distance,
                        context.time(), SpaceConfig.DEFAULT_SPEED.get(), SpaceConfig.MINIMUM_VOYAGE_SECONDS.get()));
            }
        };
    }

    private static double distance(SpacePos from, SpacePos to) {
        return from.system().equals(to.system()) ? from.distanceTo(to)
                : universe().lightYears(from, to) * METRES_PER_LIGHT_YEAR;
    }
}
