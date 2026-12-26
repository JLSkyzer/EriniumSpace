package fr.eriniumgroup.space.core.structures;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.Mirror;
import fr.eriniumgroup.space.core.blueprint.Transform;
import fr.eriniumgroup.space.core.coordinates.Box;
import org.junit.jupiter.api.Test;

class PlacementTest {
    private static Blueprint plan() {
        return Blueprint.builder(5, 3, 7).block(0, 0, 0, "minecraft:stone").anchor("door", 4, 1, 2).anchor("corner", 0, 0, 0)
                .build();
    }

    @Test
    void withoutAnAnchorTheMinimumCornerLandsOnTheTarget() {
        for (int turns = 0; turns < 4; turns++) {
            for (Mirror mirror : Mirror.values()) {
                int[] origin = Placement.origin(plan(), new Transform(turns, mirror), null, 100, 64, -30);
                assertArrayEquals(new int[] {100, 64, -30}, origin, turns + " " + mirror);
            }
        }
    }

    @Test
    void theBoxHasTheTransformedSizeAndStartsAtTheOrigin() {
        Blueprint plan = plan();
        for (int turns = 0; turns < 4; turns++) {
            Transform transform = new Transform(turns, Mirror.NONE);
            Box box = Placement.box(plan, transform, new int[] {10, 20, 30});
            int[] size = transform.size(plan);
            assertEquals(10, box.minX());
            assertEquals(20, box.minY());
            assertEquals(30, box.minZ());
            assertEquals(10 + size[0] - 1, box.maxX(), "turns " + turns);
            assertEquals(20 + size[1] - 1, box.maxY());
            assertEquals(30 + size[2] - 1, box.maxZ());
        }
    }

    @Test
    void anAnchorLandsExactlyOnTheTargetWhateverTheTransform() {
        Blueprint plan = plan();
        for (int turns = 0; turns < 4; turns++) {
            for (Mirror mirror : Mirror.values()) {
                Transform transform = new Transform(turns, mirror);
                int[] origin = Placement.origin(plan, transform, "door", -7, 70, 1234);
                int[] where = transform.apply(plan, 4, 1, 2);
                assertArrayEquals(new int[] {-7, 70, 1234},
                        new int[] {origin[0] + where[0], origin[1] + where[1], origin[2] + where[2]},
                        "the anchor moved with " + turns + " turn(s) and " + mirror);
                // Et tout le plan reste dans la boîte que l'on dit.
                Box box = Placement.box(plan, transform, origin);
                for (int x = 0; x < plan.sizeX(); x++) {
                    for (int z = 0; z < plan.sizeZ(); z++) {
                        int[] at = transform.apply(plan, x, 2, z);
                        assertEquals(true, box.contains(origin[0] + at[0], origin[1] + at[1], origin[2] + at[2]),
                                "block " + x + "," + z + " is outside the box with " + turns + " " + mirror);
                    }
                }
            }
        }
    }

    @Test
    void anAnchorThePlanDoesNotHaveIsRefused() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Placement.origin(plan(), Transform.NONE, "window", 0, 0, 0));
        assertEquals(true, e.getMessage().contains("window"), e.getMessage());
    }
}
