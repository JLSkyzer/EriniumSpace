package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/** Les trois événements livrés avec le mod : comète, tempête solaire, épave. */
public final class BuiltinEvents {
    public static final Id COMET = new Id("eriniumspace", "comet");
    public static final Id SOLAR_STORM = new Id("eriniumspace", "solar_storm");
    public static final Id WRECK = new Id("eriniumspace", "wreck");

    private BuiltinEvents() {
    }

    public static List<EventType> all() {
        return List.of(type(COMET, 3600, 1800, BuiltinEvents::cometOrbit),
                type(SOLAR_STORM, 5400, 300, (universe, random) -> Optional.empty()),
                type(WRECK, 7200, 3600, BuiltinEvents::wreckOrbit));
    }

    private interface Placement {
        Optional<Anchor> place(Universe universe, Random random);
    }

    private static EventType type(Id id, double interval, double duration, Placement placement) {
        return new EventType() {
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
            public Optional<Anchor> place(Universe universe, Random random) {
                return placement.place(universe, random);
            }
        };
    }

    /** Une ellipse allongée autour de l'étoile. */
    private static Optional<Anchor> cometOrbit(Universe universe, Random random) {
        return universe.bodies().stream().filter(body -> body.type() == BodyType.STAR).findFirst()
                .map(star -> new Anchor(star.id(), new OrbitElements(
                        star.radius() * (30 + 40 * random.nextDouble()), 0.5 + 0.2 * random.nextDouble(),
                        (random.nextDouble() - 0.5) * 0.6, random.nextDouble() * 2 * Math.PI,
                        random.nextDouble() * 2 * Math.PI, random.nextDouble() * 2 * Math.PI, 7200)));
    }

    /** Une orbite haute autour d'une planète ou d'une lune. */
    private static Optional<Anchor> wreckOrbit(Universe universe, Random random) {
        List<Body> bodies = universe.bodies().stream().filter(body -> body.type() != BodyType.STAR).toList();
        if (bodies.isEmpty()) {
            return Optional.empty();
        }
        Body body = bodies.get(random.nextInt(bodies.size()));
        return Optional.of(new Anchor(body.id(), new OrbitElements(body.radius() * (3.5 + random.nextDouble()), 0,
                (random.nextDouble() - 0.5) * 0.8, random.nextDouble() * 2 * Math.PI, 0,
                random.nextDouble() * 2 * Math.PI, 900)));
    }
}
