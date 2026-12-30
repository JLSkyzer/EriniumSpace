package fr.eriniumgroup.space.core.universe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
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
import java.util.List;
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
}
