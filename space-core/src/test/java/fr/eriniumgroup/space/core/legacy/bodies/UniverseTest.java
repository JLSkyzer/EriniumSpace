package fr.eriniumgroup.space.core.legacy.bodies;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.List;
import org.junit.jupiter.api.Test;

class UniverseTest {
    private static Body body(String name, String parent, double axis, double soi, String dimension) {
        return new Body(Id.parse("t:" + name), name, parent == null ? BodyType.STAR : BodyType.PLANET,
                parent == null ? null : Id.parse("t:" + parent),
                parent == null ? null : new OrbitElements(axis, 0, 0, 0, 0, 0, 100),
                10, 9.81, soi, 100, null,
                dimension == null ? null : new Surface(Id.parse(dimension), 0, 100, 0), 0xffffff, 0xffffff);
    }

    private final Body sun = body("sun", null, 0, 0, null);
    private final Body planet = body("planet", "sun", 10_000, 2_000, "minecraft:overworld");
    private final Body moon = body("moon", "planet", 1_000, 200, "t:moon");

    @Test
    void positionIsTheSumOfOrbitsUpToTheRoot() {
        Universe universe = Universe.of(List.of(moon, sun, planet)).universe();
        assertEquals(SpacePos.ORIGIN, universe.positionOf(sun.id(), 42));
        assertEquals(new SpacePos(11_000, 0, 0), universe.positionOf(moon.id(), 0));
        assertEquals(new SpacePos(0, 0, 11_000), universe.positionOf(moon.id(), 25));
    }

    @Test
    void dominantBodyIsTheSmallestSphereContainingThePoint() {
        Universe universe = Universe.of(List.of(sun, planet, moon)).universe();
        assertEquals(moon, universe.dominantBodyAt(new SpacePos(11_050, 0, 0), 0));
        assertEquals(planet, universe.dominantBodyAt(new SpacePos(9_000, 0, 0), 0));
        assertEquals(sun, universe.dominantBodyAt(new SpacePos(0, 500_000, 0), 0));
    }

    @Test
    void findsBodiesByDimension() {
        Universe universe = Universe.of(List.of(sun, planet, moon)).universe();
        assertEquals(moon, universe.bodyByDimension(Id.parse("t:moon")).orElseThrow());
        assertTrue(universe.bodyByDimension(Id.parse("t:none")).isEmpty());
    }

    @Test
    void missingParentDropsOnlyThatBranch() {
        Universe.Built built = Universe.of(List.of(sun, planet, body("lost", "nowhere", 5, 1, null),
                body("child", "lost", 5, 1, null)));
        assertEquals(2, built.universe().bodies().size());
        assertEquals(2, built.problems().size());
    }

    @Test
    void cyclesAreRejected() {
        Universe.Built built = Universe.of(List.of(sun, body("a", "b", 5, 1, null), body("b", "a", 5, 1, null)));
        assertEquals(1, built.universe().bodies().size());
        assertFalse(built.problems().isEmpty());
    }

    @Test
    void secondRootAndDuplicateDimensionAreReported() {
        Universe.Built built = Universe.of(List.of(sun, body("zz", null, 0, 0, null), planet,
                body("twin", "sun", 500, 10, "minecraft:overworld")));
        assertEquals(2, built.problems().size(), built.problems()::toString);
        assertTrue(built.universe().body(Id.parse("t:sun")).isPresent());
        assertTrue(built.universe().body(Id.parse("t:zz")).isEmpty());
        assertEquals(planet, built.universe().bodyByDimension(Id.parse("minecraft:overworld")).orElseThrow());
    }

    @Test
    void emptyUniverseIsUsableAndUnknownBodyFails() {
        Universe universe = Universe.of(List.of()).universe();
        assertTrue(universe.bodies().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> universe.positionOf(Id.parse("t:x"), 0));
    }

    @Test
    void idsAreValidated() {
        assertEquals("a:b/c", Id.parse("a:b/c").toString());
        assertThrows(IllegalArgumentException.class, () -> Id.parse("nocolon"));
        assertThrows(IllegalArgumentException.class, () -> Id.parse("Bad:x"));
        assertThrows(IllegalArgumentException.class, () -> Id.parse("a:"));
    }
}
