package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Function;

/**
 * La comète, la tempête solaire et l'épave du prototype. Elles partiront avec le contenu dans le mod d'exemple ; le
 * moteur ne les traite pas autrement que celles d'un autre mod.
 */
final class PrototypeEvents {
    static final Id COMET = new Id(EriniumSpace.ID, "comet");
    static final Id SOLAR_STORM = new Id(EriniumSpace.ID, "solar_storm");
    static final Id WRECK = new Id(EriniumSpace.ID, "wreck");

    private PrototypeEvents() {
    }

    static boolean prototype(Id type) {
        return type.equals(COMET) || type.equals(SOLAR_STORM) || type.equals(WRECK);
    }

    static List<SpaceEventType> types() {
        return List.of(type(COMET, 3600, 1800, PrototypeEvents::cometOrbit),
                type(SOLAR_STORM, 5400, 300, context -> Optional.empty()),
                type(WRECK, 7200, 3600, PrototypeEvents::wreckOrbit));
    }

    private static SpaceEventType type(Id id, double interval, double duration,
            Function<EventContext, Optional<Anchor>> placement) {
        return new SpaceEventType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public double interval() {
                return interval;
            }

            @Override
            public double duration() {
                return duration;
            }

            @Override
            public Optional<Anchor> place(EventContext context) {
                return placement.apply(context);
            }
        };
    }

    /** Le prototype ne connaît que le système par défaut. */
    private static List<Body> bodies(EventContext context, boolean stars) {
        return context.universe().bodies().stream()
                .filter(body -> body.system().equals(StarSystem.DEFAULT) && body.type().equals(Body.STAR) == stars)
                .toList();
    }

    /** Une ellipse allongée autour de l'étoile. */
    private static Optional<Anchor> cometOrbit(EventContext context) {
        Random random = context.random();
        return bodies(context, true).stream().findFirst().map(star -> around(star, new OrbitElements(
                star.radius() * (30 + 40 * random.nextDouble()), 0.5 + 0.2 * random.nextDouble(),
                (random.nextDouble() - 0.5) * 0.6, random.nextDouble() * 2 * Math.PI,
                random.nextDouble() * 2 * Math.PI, random.nextDouble() * 2 * Math.PI, 7200)));
    }

    /** Une orbite haute autour d'une planète ou d'une lune. */
    private static Optional<Anchor> wreckOrbit(EventContext context) {
        Random random = context.random();
        List<Body> bodies = bodies(context, false);
        if (bodies.isEmpty()) {
            return Optional.empty();
        }
        Body body = bodies.get(random.nextInt(bodies.size()));
        return Optional.of(around(body, new OrbitElements(body.radius() * (3.5 + random.nextDouble()), 0,
                (random.nextDouble() - 0.5) * 0.8, random.nextDouble() * 2 * Math.PI, 0,
                random.nextDouble() * 2 * Math.PI, 900)));
    }

    private static Anchor around(Body body, OrbitElements orbit) {
        return new Anchor(Ref.body(body.id()), Motion.kepler(orbit));
    }
}
