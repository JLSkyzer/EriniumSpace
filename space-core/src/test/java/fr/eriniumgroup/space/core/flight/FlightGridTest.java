package fr.eriniumgroup.space.core.flight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FlightGridTest {
    private static final FlightZone ZONE =
            new FlightZone(Id.parse("t:flight"), Id.parse("t:sol"), 16384, 128, 20, 2000, 4000);

    @Test
    void theFirstFreeCellIsTheOrigin() {
        assertEquals(new FlightGrid.Cell(0, 0), FlightGrid.free(Set.of()));
    }

    @Test
    void aTakenCellIsNeverGivenAndTheGridGrowsAroundTheOrigin() {
        Set<FlightGrid.Cell> used = new HashSet<>();
        for (int i = 0; i < 121; i++) {
            FlightGrid.Cell cell = FlightGrid.free(used);
            assertTrue(used.add(cell), () -> "given twice: " + cell);
            // Les n² premières cases, n impair, remplissent le carré centré : rien n'est sauté.
            int side = (int) Math.sqrt(used.size());
            if (side * side == used.size() && side % 2 == 1) {
                int ring = side / 2;
                assertTrue(used.stream().allMatch(c -> Math.abs(c.x()) <= ring && Math.abs(c.z()) <= ring),
                        () -> "left the square of side " + side + ": " + used);
            }
        }
    }

    @Test
    void aFreedCellIsGivenBackBeforeGoingFurther() {
        Set<FlightGrid.Cell> used = new HashSet<>();
        for (int i = 0; i < 25; i++) {
            used.add(FlightGrid.free(used));
        }
        FlightGrid.Cell hole = new FlightGrid.Cell(-1, 1);
        assertTrue(used.remove(hole));
        assertEquals(hole, FlightGrid.free(used));
    }

    @Test
    void theOriginOfACellIsItsPlaceInTheZone() {
        assertEquals(new WorldPos(ZONE.dimension(), new Vec3d(0, 128, 0), Quat.IDENTITY),
                FlightGrid.origin(ZONE, new FlightGrid.Cell(0, 0)));
        assertEquals(new WorldPos(ZONE.dimension(), new Vec3d(-32768, 128, 49152), Quat.IDENTITY),
                FlightGrid.origin(ZONE, new FlightGrid.Cell(-2, 3)));
    }

    @Test
    void aFarCellDoesNotWrapAround() {
        assertEquals(3_276_800_000.0, FlightGrid.origin(ZONE, new FlightGrid.Cell(200_000, 0)).position().x());
    }
}
