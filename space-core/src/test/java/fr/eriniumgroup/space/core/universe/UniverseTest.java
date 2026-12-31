package fr.eriniumgroup.space.core.universe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Dominance;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class UniverseTest {
    private static final Id ALPHA = Id.parse("t:alpha");
    private static final Id BETA = Id.parse("t:beta");
    private static final Id SUN = Id.parse("t:sun");
    private static final Id PLANET = Id.parse("t:planet");
    private static final Id MOON = Id.parse("t:moon");
    private static final Id OVERWORLD = Id.parse("minecraft:overworld");

    private final Motions motions = new Motions();

    private static List<StarSystem> systems() {
        return List.of(StarSystem.builder(ALPHA).build(),
                StarSystem.builder(BETA).position(new GalacticPos(4.2, 0, 0)).build());
    }

    private static Body.Builder body(Id id) {
        return Body.builder(id).system(ALPHA).radius(10);
    }

    private static Motion circle(double axis, double period) {
        return Motion.kepler(new OrbitElements(axis, 0, 0, 0, 0, 0, period));
    }

    private final Body sun = body(SUN).type(Body.STAR).luminosity(1).build();
    private final Body planet = body(PLANET).parent(SUN).motion(circle(10_000, 100)).sphereOfInfluence(2_000).build();
    private final Body moon = body(MOON).parent(PLANET).motion(circle(1_000, 100)).sphereOfInfluence(200).build();

    private Universes.Built build(Body... bodies) {
        return Universes.of(systems(), List.of(bodies), motions);
    }

    @Test
    void positionIsTheSumOfTheMotionsUpToTheOrigin() {
        Universe universe = build(moon, sun, planet).universe();
        assertEquals(SpacePos.origin(ALPHA), universe.poseOf(Ref.body(SUN), 42).orElseThrow().position());
        assertEquals(new SpacePos(ALPHA, 11_000, 0, 0), universe.poseOf(Ref.body(MOON), 0).orElseThrow().position());
        Pose quarter = universe.poseOf(Ref.body(MOON), 25).orElseThrow();
        assertEquals(0, quarter.position().distanceTo(new SpacePos(ALPHA, 0, 0, 11_000)), 1e-6);
        // La vitesse s'ajoute comme la position : les deux orbites tournent ensemble.
        assertEquals(2 * Math.PI * 11_000 / 100, quarter.velocity().length(), 1e-6);
        assertEquals(SpacePos.origin(BETA), universe.poseOf(Ref.system(BETA), 0).orElseThrow().position());
        assertTrue(universe.poseOf(Ref.body(Id.parse("t:none")), 0).isEmpty());
        assertTrue(universe.poseOf(new Ref(Ref.BODY, "not an id"), 0).isEmpty());
    }

    @Test
    void twoSystemsAreNeverMixed() {
        Universe universe = build(sun).universe();
        SpacePos inAlpha = new SpacePos(ALPHA, 1_000, 0, 0);
        SpacePos inBeta = SpacePos.origin(BETA);
        assertThrows(IllegalArgumentException.class, () -> inAlpha.relativeTo(inBeta));
        assertEquals(4.2, universe.lightYears(inAlpha, inBeta), 1e-9);
        assertEquals(1_000 / 9.4607304725808e15, universe.lightYears(inAlpha, SpacePos.origin(ALPHA)), 1e-20);
        assertThrows(IllegalArgumentException.class,
                () -> universe.lightYears(inAlpha, SpacePos.origin(Id.parse("t:none"))));
    }

    @Test
    void theDefaultSystemExistsWithoutBeingDeclared() {
        Universes.Built built = Universes.of(List.of(), List.of(Body.builder(SUN).radius(1).build()), motions);
        assertTrue(built.problems().isEmpty(), built.problems()::toString);
        assertEquals(StarSystem.DEFAULT, built.universe().systems().iterator().next().id());
    }

    @Test
    void dominantBodyIsTheSmallestSphereContainingThePoint() {
        Universe universe = build(sun, planet, moon).universe();
        assertEquals(MOON, universe.dominantBodyAt(new SpacePos(ALPHA, 11_050, 0, 0), 0).orElseThrow().id());
        assertEquals(PLANET, universe.dominantBodyAt(new SpacePos(ALPHA, 9_000, 0, 0), 0).orElseThrow().id());
        assertTrue(universe.dominantBodyAt(new SpacePos(ALPHA, 0, 500_000, 0), 0).isEmpty());
        assertTrue(universe.dominantBodyAt(new SpacePos(BETA, 11_050, 0, 0), 0).isEmpty());
    }

    @Test
    void oneBodyHasSeveralSurfacesAndSeveralBodiesShareADimension() {
        Surface ground = Surface.builder(Surface.MAIN, OVERWORLD).box(new Box(0, 0, 0, 99, 319, 99)).heights(300, 400)
                .build();
        Surface under = Surface.builder(Id.parse("t:under"), OVERWORLD).box(new Box(0, -64, 0, 99, -1, 99))
                .heights(-10, -5).build();
        Body home = body(PLANET).surface(ground).surface(under).build();
        Body far = body(MOON).surface(Surface.builder(Surface.MAIN, OVERWORLD).box(new Box(1000, 0, 0, 1099, 319, 99))
                .heights(300, 400).build()).build();
        Universes.Built built = build(home, far);
        assertTrue(built.problems().isEmpty(), built.problems()::toString);
        Universe universe = built.universe();
        assertEquals(2, universe.body(PLANET).orElseThrow().surfaces().size());
        assertEquals(MOON, universe.bodyByDimension(OVERWORLD).orElseThrow().id(), "the first by identifier");
        assertEquals(PLANET, universe.bodyAt(OVERWORLD, 5, -20, 5).orElseThrow().id());
        assertEquals(MOON, universe.bodyAt(OVERWORLD, 1005, 10, 5).orElseThrow().id());
        assertTrue(universe.bodyAt(OVERWORLD, 500, 10, 5).isEmpty());
        assertEquals(List.of(MOON, PLANET), universe.bodiesIn(OVERWORLD).stream().map(Body::id).toList());
        // La recherche par monde passe par un index : un monde sans surface rend vide, et la liste rendue ne se modifie pas.
        assertTrue(universe.bodiesIn(Id.parse("t:nowhere")).isEmpty());
        assertTrue(universe.bodyAt(Id.parse("t:nowhere"), 0, 0, 0).isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> universe.bodiesIn(OVERWORLD).add(far));
    }

    @Test
    void overlappingSurfacesOfTwoBodiesKeepTheFirstOnly() {
        Surface everywhere = Surface.builder(Surface.MAIN, OVERWORLD).heights(300, 400).build();
        Universes.Built built = build(body(MOON).surface(everywhere).build(),
                body(PLANET).surface(everywhere).build());
        assertEquals(1, built.problems().size(), built.problems()::toString);
        assertEquals(PLANET, built.problems().get(0).id());
        assertTrue(built.universe().body(PLANET).orElseThrow().surfaces().isEmpty());
        assertEquals(1, built.universe().body(MOON).orElseThrow().surfaces().size());
    }

    @Test
    void aMissingParentOrSystemDropsOnlyThatBranch() {
        Universes.Built built = build(sun, planet,
                body(Id.parse("t:lost")).parent(Id.parse("t:nowhere")).build(),
                body(Id.parse("t:child")).parent(Id.parse("t:lost")).build(),
                body(Id.parse("t:astray")).system(Id.parse("t:gone")).build(),
                body(Id.parse("t:abroad")).system(BETA).parent(SUN).build());
        assertEquals(2, built.universe().bodies().size());
        assertEquals(4, built.problems().size(), built.problems()::toString);
    }

    @Test
    void parentsInALoopAreRefusedWithAMessage() {
        Universes.Built built = build(sun, body(Id.parse("t:a")).parent(Id.parse("t:b")).build(),
                body(Id.parse("t:b")).parent(Id.parse("t:a")).build());
        assertEquals(1, built.universe().bodies().size());
        assertEquals(2, built.problems().size(), built.problems()::toString);
        assertTrue(built.problems().get(0).message().text().contains("loop"), built.problems()::toString);
    }

    /** Une loi qui suit un autre astre, nommé dans ses paramètres : la boucle ne passe pas par les parents. */
    private static final class Follow implements MotionType {
        @Override
        public Id id() {
            return Id.parse("t:follow");
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            String target = com.google.gson.JsonParser.parseString(anchor.motion().params()).getAsJsonObject()
                    .get("target").getAsString();
            return context -> context.poseOf(Ref.body(Id.parse(target))).orElse(null);
        }
    }

    @Test
    void motionsReferringToEachOtherAreRefusedWithAMessage() {
        motions.register(new Follow());
        Universes.Built built = build(sun,
                body(Id.parse("t:a")).motion(new Motion(Id.parse("t:follow"), "{\"target\":\"t:b\"}")).build(),
                body(Id.parse("t:b")).motion(new Motion(Id.parse("t:follow"), "{\"target\":\"t:a\"}")).build());
        assertEquals(1, built.universe().bodies().size(), built.problems()::toString);
        assertTrue(built.problems().stream().allMatch(p -> p.message().text().contains("loop")), built.problems()::toString);
    }

    @Test
    void anUnknownMotionIsKeptButHasNoPosition() {
        Motion gone = new Motion(Id.parse("gone:x"), "{}");
        Universes.Built built = build(sun, body(PLANET).parent(SUN).motion(gone).build(),
                body(MOON).parent(PLANET).build());
        assertTrue(built.problems().isEmpty(), built.problems()::toString);
        assertEquals(gone, built.universe().body(PLANET).orElseThrow().motion());
        assertTrue(built.universe().poseOf(Ref.body(PLANET), 0).isEmpty());
        assertTrue(built.universe().poseOf(Ref.body(MOON), 0).isEmpty(), "what follows it has no place either");
        MotionContext context = Universes.context(built.universe(), 0);
        assertNull(motions.at(new Anchor(Ref.body(SUN), gone), context));
        assertEquals(new Vec3d(0, 0, 0), motions.at(new Anchor(Ref.body(SUN), Motion.still()), context).position()
                .relativeTo(SpacePos.origin(ALPHA)));
    }

    @Test
    void changesMadeInGameWinOverDataPacksWhichWinOverCode() {
        BodyLayers layers = new BodyLayers();
        layers.bodies().declare(SUN, sun);
        layers.bodies().declare(PLANET, planet);
        layers.data(systems(), List.of(planet.toBuilder().gravity(2).build()));
        assertEquals(2, gravity(layers, PLANET));
        layers.bodies().put(PLANET, planet.toBuilder().gravity(3).build());
        layers.data(systems(), List.of(planet.toBuilder().gravity(4).build()));
        assertEquals(3, gravity(layers, PLANET), "a data pack reload does not undo a change made in game");
        Universe before = layers.build(motions).universe();

        BodyLayers kept = layers.copy();
        layers.bodies().remove(PLANET);
        Universe without = layers.build(motions).universe();
        assertTrue(without.body(PLANET).isEmpty(), "the removal mark hides the data pack and the code");
        assertEquals(java.util.Set.of(Ref.body(PLANET)), Universes.changes(before, without).removed());
        assertEquals(java.util.Set.of(Ref.body(PLANET)), Universes.changes(without, before).added());
        assertTrue(kept.build(motions).universe().body(PLANET).isPresent(), "the copy is independent");

        layers.bodies().reset(PLANET);
        Universe again = layers.build(motions).universe();
        assertEquals(4, again.body(PLANET).orElseThrow().gravity());
        Universes.Changes changes = Universes.changes(before, again);
        assertEquals(java.util.Set.of(Ref.body(PLANET)), changes.changed());
        assertTrue(changes.added().isEmpty() && changes.removed().isEmpty());
        assertTrue(Universes.changes(again, layers.build(motions).universe()).isEmpty(), "same definitions");

        layers.data(systems(), List.of());
        assertEquals(planet.gravity(), gravity(layers, PLANET), "the code declaration comes back");
    }

    private double gravity(BodyLayers layers, Id id) {
        return layers.build(motions).universe().body(id).orElseThrow().gravity();
    }

    // L'astre dominant : ce qu'une recherche calcule

    /** Une loi du moteur dont chaque calcul est compté ; les bornes qu'elle annonce sont celles qu'on lui donne. */
    private static class Counted implements MotionType {
        final MotionType real;
        int computed;
        int read;

        Counted(Id law) {
            this.real = new Motions().type(law).orElseThrow();
        }

        @Override
        public Id id() {
            return real.id();
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            read++;
            Function<MotionContext, Pose> law = real.read(anchor);
            return context -> {
                computed++;
                return law.apply(context);
            };
        }

        @Override
        public double maxSpeed(Motion motion) {
            return real.maxSpeed(motion);
        }

        @Override
        public DistanceRange distance(Motion motion) {
            return real.distance(motion);
        }
    }

    private Counted counted(Counted law) {
        motions.replace(law);
        return law;
    }

    private static Body.Builder fixed(String id, double x, double reach) {
        return body(Id.parse(id)).motion(Motion.fixed(x, 0, 0)).sphereOfInfluence(reach);
    }

    @Test
    void dominantBodyStopsAtTheFirstOneInside() {
        Counted law = counted(new Counted(Motion.FIXED));
        Universe universe = build(fixed("t:a", 0, 3_000).build(), fixed("t:b", 100, 2_000).build(),
                fixed("t:c", 200, 1_000).build()).universe();
        law.computed = 0;
        assertEquals(Id.parse("t:c"), universe.dominantBodyAt(new SpacePos(ALPHA, 10, 0, 0), 0).orElseThrow().id());
        assertEquals(1, law.computed, "the smallest sphere holds the point: the others need no place");
    }

    @Test
    void otherSystemsCostNothing() {
        Counted law = counted(new Counted(Motion.FIXED));
        Universe universe = build(fixed("t:a", 0, 3_000).build(), fixed("t:b", 100, 2_000).build()).universe();
        law.computed = 0;
        assertTrue(universe.dominantBodyAt(new SpacePos(BETA, 10, 0, 0), 0).isEmpty());
        assertEquals(0, law.computed);
    }

    /** Une étoile et mille planètes autour, toutes loin de son centre. */
    private List<Body> thousandPlanets() {
        List<Body> bodies = new ArrayList<>(List.of(sun.toBuilder().sphereOfInfluence(1e12).build()));
        for (int i = 0; i < 1_000; i++) {
            bodies.add(body(Id.parse("t:p" + i)).parent(SUN).motion(circle(1e6 + i * 1e4, 1_000 + i))
                    .sphereOfInfluence(2_000).build());
        }
        return bodies;
    }

    @Test
    void aBodyThatCannotReachThePointCostsNoLaw() {
        Counted still = counted(new Counted(Motion.FIXED));
        Counted orbit = counted(new Counted(Motion.KEPLER));
        Universe universe = Universes.of(systems(), thousandPlanets(), motions).universe();
        still.computed = 0;
        orbit.computed = 0;
        assertEquals(SUN, universe.dominantBodyAt(SpacePos.origin(ALPHA), 5).orElseThrow().id());
        assertEquals(1, still.computed + orbit.computed, "only the star may hold its own centre");
    }

    @Test
    void aLawWithoutARangeIsStillAsked() {
        Counted orbit = counted(new Counted(Motion.KEPLER) {
            @Override
            public DistanceRange distance(Motion motion) {
                return DistanceRange.ANY;
            }
        });
        Universe universe = Universes.of(systems(), thousandPlanets(), motions).universe();
        SpacePos last = universe.poseOf(Ref.body(Id.parse("t:p999")), 5).orElseThrow().position();
        orbit.computed = 0;
        assertEquals(Id.parse("t:p999"), universe.dominantBodyAt(last, 5).orElseThrow().id());
        orbit.computed = 0;
        assertEquals(SUN, universe.dominantBodyAt(SpacePos.origin(ALPHA), 5).orElseThrow().id());
        assertEquals(1_000, orbit.computed, "nothing says that these planets are far away");
    }

    /** Une borne qui lève, ou qui n'en est pas une, vaut « inconnue » ; elle est dite une fois, pas à chaque question. */
    @Test
    void aRangeThatFailsIsUnknownAndSaidOnce() {
        for (boolean thrown : new boolean[] {true, false}) {
            Motions broken = new Motions();
            List<Throwable> said = new ArrayList<>();
            broken.onFailure((type, error) -> said.add(error));
            broken.replace(new Counted(Motion.KEPLER) {
                @Override
                public DistanceRange distance(Motion motion) {
                    return thrown ? new DistanceRange(5, -1) : null;
                }
            });
            Universe universe = Universes.of(systems(), thousandPlanets(), broken).universe();
            for (int i = 0; i < 3; i++) {
                SpacePos there = universe.poseOf(Ref.body(Id.parse("t:p" + i)), 5).orElseThrow().position();
                assertEquals(Id.parse("t:p" + i), universe.dominantBodyAt(there, 5).orElseThrow().id());
            }
            assertEquals(1, said.size(), said::toString);
        }
    }

    @Test
    void aParentIsPlacedOnce() {
        Counted still = counted(new Counted(Motion.FIXED));
        Counted orbit = counted(new Counted(Motion.KEPLER));
        List<Body> bodies = new ArrayList<>(List.of(sun, planet.toBuilder().motion(Motion.fixed(1e6, 0, 0)).build()));
        for (int i = 0; i < 20; i++) {
            bodies.add(body(Id.parse("t:m" + i)).parent(PLANET).motion(circle(1_000, 100 + i)).sphereOfInfluence(500)
                    .build());
        }
        Universe universe = Universes.of(systems(), bodies, motions).universe();
        SpacePos opposite = new SpacePos(ALPHA, 1_000_000 - 1_000, 0, 0);
        still.computed = 0;
        orbit.computed = 0;
        assertEquals(PLANET, universe.dominantBodyAt(opposite, 0).orElseThrow().id());
        assertEquals(20, orbit.computed, "each moon may be there");
        assertEquals(2, still.computed, "the star and the planet are placed once, not once for each moon");
    }

    /** L'ancien parcours, gardé pour comparer : tous les astres, un à un, dans l'ordre des identifiants. */
    private static Optional<Body> oldWalk(Universe universe, SpacePos at, double time) {
        Body best = null;
        int rank = 0;
        for (Body body : universe.bodies()) {
            double reach = body.sphereOfInfluence();
            if (reach <= 0 || !body.system().equals(at.system())) {
                continue;
            }
            int its = Dominance.of(body).priority();
            if (best != null && (its < rank || its == rank && reach >= best.sphereOfInfluence())) {
                continue;
            }
            Optional<Pose> pose = universe.poseOf(Ref.body(body.id()), time);
            if (pose.isPresent() && pose.get().position().distanceTo(at) <= reach) {
                best = body;
                rank = its;
            }
        }
        return Optional.ofNullable(best);
    }

    private static Motion randomMotion(Random random, double size) {
        double axis = size * (0.2 + random.nextDouble());
        return switch (random.nextInt(5)) {
            case 0 -> Motion.fixed(random.nextGaussian() * size, random.nextGaussian() * size,
                    random.nextGaussian() * size);
            case 1 -> Motion.linear(new Vec3d(random.nextGaussian() * size, 0, random.nextGaussian() * size),
                    new Vec3d(random.nextGaussian(), random.nextGaussian(), 0), 0);
            case 2 -> Motion.hyperbolic(axis, 1.1 + random.nextDouble(), random.nextDouble(), random.nextDouble(),
                    random.nextDouble(), 0, 1e-3);
            default -> Motion.kepler(new OrbitElements(axis, random.nextDouble() * 0.9, random.nextDouble() * 3,
                    random.nextDouble() * 6, random.nextDouble() * 6, random.nextDouble() * 6,
                    100 + random.nextDouble() * 10_000));
        };
    }

    @Test
    void dominanceIsUnchanged() {
        Random random = new Random(20_261_231);
        List<Body> bodies = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            Body.Builder made = body(Id.parse("t:r" + random.nextInt(1_000_000) + "_" + i));
            double size = 1e9;
            // Jusqu'à quatre étages : une lune de lune se rejette aussi depuis l'origine du système.
            if (i > 3 && random.nextInt(4) > 0) {
                Body parent = bodies.get(random.nextInt(bodies.size()));
                made.parent(parent.id());
                size = Math.max(1e4, parent.sphereOfInfluence() * 0.7);
            }
            made.motion(randomMotion(random, size));
            // Quelques sphères égales, quelques nulles, quelques rangs : les départages comptent aussi.
            made.sphereOfInfluence(random.nextInt(12) == 0 ? 0 : random.nextInt(6) == 0 ? 1e6
                    : Math.pow(10, 3 + random.nextDouble() * 6));
            if (random.nextInt(10) == 0) {
                made.component(Dominance.COMPONENT, new Dominance(random.nextInt(5) - 2).toJson());
            }
            bodies.add(made.build());
        }
        Universes.Built built = Universes.of(systems(), bodies, motions);
        assertTrue(built.problems().isEmpty(), built.problems()::toString);
        Universe universe = built.universe();
        int held = 0;
        for (int i = 0; i < 1_000; i++) {
            double time = random.nextDouble() * 50_000 - 10_000;
            Body near = bodies.get(random.nextInt(bodies.size()));
            double around = Math.max(near.sphereOfInfluence(), 1_000) * 1.5;
            SpacePos at = universe.poseOf(Ref.body(near.id()), time).orElseThrow().position()
                    .plus(new Vec3d((random.nextDouble() - 0.5) * around, (random.nextDouble() - 0.5) * around,
                            (random.nextDouble() - 0.5) * around));
            Optional<Id> expected = oldWalk(universe, at, time).map(Body::id);
            assertEquals(expected, universe.dominantBodyAt(at, time).map(Body::id), "point " + i + " at " + time);
            held += expected.isPresent() ? 1 : 0;
        }
        assertTrue(held > 300, "too few points are held to compare anything: " + held);
    }

    // Les lois gardées

    @Test
    void aCachedLawFollowsItsAnchor() {
        Counted law = counted(new Counted(Motion.FIXED));
        MotionCache cache = new MotionCache(motions);
        MotionContext context = Universes.context(build(sun).universe(), 0);
        Ref thing = Ref.object(new UUID(0, 1));
        Anchor here = new Anchor(Ref.system(ALPHA), Motion.fixed(5, 0, 0));
        law.read = 0;
        Function<MotionContext, Pose> first = cache.of(thing, here);
        assertEquals(new SpacePos(ALPHA, 5, 0, 0), first.apply(context).position());
        assertSame(first, cache.of(thing, here));
        assertEquals(1, law.read, "the parameters are read once");

        Anchor there = new Anchor(Ref.system(ALPHA), Motion.fixed(7, 0, 0));
        assertEquals(new SpacePos(ALPHA, 7, 0, 0), cache.of(thing, there).apply(context).position());
        assertEquals(new SpacePos(ALPHA, 9, 0, 0), cache.of(Ref.object(new UUID(0, 2)),
                new Anchor(Ref.system(ALPHA), Motion.fixed(9, 0, 0))).apply(context).position());
        assertEquals(new SpacePos(ALPHA, 7, 0, 0), cache.of(thing, there).apply(context).position());

        Function<MotionContext, Pose> before = cache.of(thing, there);
        cache.forget(thing);
        assertNotSame(before, cache.of(thing, there));
        before = cache.of(thing, there);
        cache.clear();
        assertNotSame(before, cache.of(thing, there));
    }

    @Test
    void aCachedLawThatCannotServeGivesNoPlace() {
        List<Throwable> said = new ArrayList<>();
        motions.onFailure((type, error) -> said.add(error));
        MotionCache cache = new MotionCache(motions);
        MotionContext context = Universes.context(build(sun).universe(), 0);
        Anchor unknown = new Anchor(Ref.system(ALPHA), new Motion(Id.parse("gone:x"), "{}"));
        assertNull(cache.of(Ref.object(new UUID(0, 1)), unknown).apply(context));
        Anchor broken = new Anchor(Ref.system(ALPHA), new Motion(Motion.FIXED, "{\"w\":1}"));
        for (int i = 0; i < 3; i++) {
            assertNull(cache.of(Ref.object(new UUID(0, 2)), broken).apply(context));
        }
        assertEquals(1, said.size(), said::toString);
    }

    /** Où ranger une chose par rapport à son repère, selon que ce repère peut tourner et ce que dit la loi. */
    @Test
    void aSpanHoldsWhatATurningFrameCarries() {
        double[] told = {0, 0};
        Id bolted = Id.parse("t:bolted");
        motions.register(new Counted(Motion.FIXED) {
            @Override
            public Id id() {
                return bolted;
            }

            @Override
            public double maxSpeed(Motion motion) {
                return told[0];
            }

            @Override
            public DistanceRange distance(Motion motion) {
                return new DistanceRange(0, told[1]);
            }
        });
        MotionContext context = Universes.context(build(sun).universe(), 0);
        Anchor mod = new Anchor(Ref.body(SUN), new Motion(bolted, "{\"x\":30,\"y\":40}"));
        Vec3d arm = new Vec3d(30, 40, 0);

        told[0] = 7;
        told[1] = 60;
        assertEquals(new MotionCache.Span(arm, 0, 7), span(mod, true, context), "nothing turns it: its own speed");
        assertEquals(new MotionCache.Span(Vec3d.ZERO, 60, 0), span(mod, false, context), "anywhere it says it may be");
        told[1] = Double.POSITIVE_INFINITY;
        assertEquals(new MotionCache.Span(arm, 0, 7), span(mod, true, context));
        assertEquals(new MotionCache.Span(arm, 0, Double.POSITIVE_INFINITY), span(mod, false, context),
                "it says nothing of its distance: its speed leaves out what the turning brings");

        Anchor fixed = new Anchor(Ref.body(SUN), Motion.fixed(30, 40, 0));
        assertEquals(new MotionCache.Span(arm, 0, 0), span(fixed, true, context));
        MotionCache.Span ball = span(fixed, false, context);
        assertEquals(Vec3d.ZERO, ball.local());
        assertTrue(ball.reach() >= 50 && ball.reach() < 50 + 1e-6 && ball.speed() == 0, ball::toString);

        // Une orbite n'est pas tournée par ce qu'elle entoure.
        Anchor orbit = new Anchor(Ref.body(SUN), circle(100, 1_000));
        assertEquals(span(orbit, true, context), span(orbit, false, context));
        assertEquals(new Vec3d(100, 0, 0), span(orbit, false, context).local());
    }

    private MotionCache.Span span(Anchor anchor, boolean upright, MotionContext context) {
        return new MotionCache(motions).span(Ref.object(new UUID(0, 1)), anchor, upright, context).orElseThrow();
    }
}
