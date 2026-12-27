package fr.eriniumgroup.space.core.generation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GalaxyGridTest {
    private final GalaxyGrid grid = new GalaxyGrid(20);

    private static GalacticPos at(double x, double y, double z) {
        return new GalacticPos(x, y, z);
    }

    @Test
    void aPositionIsInExactlyOneCellWhateverTheSize() {
        Random random = new Random(7);
        for (double size : new double[] {20, 0.1, 3.7, 1e-3, 12345.678}) {
            GalaxyGrid sized = new GalaxyGrid(size);
            for (int i = 0; i < 2000; i++) {
                GalacticPos position = at((random.nextDouble() - 0.5) * 1e4, (random.nextDouble() - 0.5) * 1e4,
                        (random.nextDouble() - 0.5) * 1e4);
                GalaxyCell cell = sized.cellAt(position);
                GalacticPos low = sized.origin(cell);
                GalacticPos high = sized.origin(new GalaxyCell(cell.x() + 1, cell.y() + 1, cell.z() + 1));
                String where = "size " + size + " at " + position + " in " + cell;
                assertTrue(low.x() <= position.x() && position.x() < high.x(), where);
                assertTrue(low.y() <= position.y() && position.y() < high.y(), where);
                assertTrue(low.z() <= position.z() && position.z() < high.z(), where);
            }
        }
    }

    @Test
    void aFaceBelongsToTheCellThatStartsThere() {
        assertEquals(new GalaxyCell(0, 0, 0), grid.cellAt(at(0, 0, 0)));
        assertEquals(new GalaxyCell(0, 0, 0), grid.cellAt(at(-0.0, 19.999999, 0)));
        assertEquals(new GalaxyCell(1, 0, 0), grid.cellAt(at(20, 0, 0)));
        assertEquals(new GalaxyCell(-1, 0, 0), grid.cellAt(at(-1e-9, 0, 0)));
        assertEquals(new GalaxyCell(-1, 0, 0), grid.cellAt(at(-20, 0, 0)));
        assertEquals(new GalaxyCell(-2, 0, 0), grid.cellAt(at(-20.000001, 0, 0)));
        assertEquals(new GalaxyCell(3, -1, 5), grid.cellAt(at(61, -0.5, 100)));
    }

    @Test
    void theOriginIsTheCornerWithTheSmallestIndices() {
        assertEquals(at(40, -20, 0), grid.origin(new GalaxyCell(2, -1, 0)));
        assertEquals(at(0, 0, 0), grid.origin(new GalaxyCell(0, 0, 0)));
    }

    @Test
    void aroundCountsTheWholeCube() {
        GalacticPos centre = at(55, -3, 21);
        GalaxyCell own = grid.cellAt(centre);
        for (int radius = 0; radius <= 3; radius++) {
            List<GalaxyCell> cells = grid.around(centre, radius);
            int side = 2 * radius + 1;
            assertEquals(side * side * side, cells.size(), "radius " + radius);
            assertEquals(cells.size(), new HashSet<>(cells).size(), "no cell twice at radius " + radius);
            assertEquals(own, cells.get(0), "the own cell first");
            for (GalaxyCell cell : cells) {
                assertTrue(Math.abs(cell.x() - own.x()) <= radius && Math.abs(cell.y() - own.y()) <= radius
                        && Math.abs(cell.z() - own.z()) <= radius, cell + " is outside radius " + radius);
            }
        }
        assertEquals(List.of(own), grid.around(centre, 0));
    }

    @Test
    void aroundGoesFromTheNearestToTheFarthestAndIsTheSameEveryTime() {
        List<GalaxyCell> cells = grid.around(GalaxyCell.parse("0_0_0"), 2);
        long previous = -1;
        for (GalaxyCell cell : cells) {
            long distance = cell.x() * cell.x() + cell.y() * cell.y() + cell.z() * cell.z();
            assertTrue(distance >= previous, "not nearest first at " + cell);
            previous = distance;
        }
        assertEquals(cells, grid.around(GalaxyCell.parse("0_0_0"), 2));
        // À égale distance, les indices croissants.
        assertEquals(new GalaxyCell(-1, 0, 0), cells.get(1));
        assertEquals(new GalaxyCell(1, 0, 0), cells.get(6));
    }

    @Test
    void theRadiusAndTheSizeAreChecked() {
        assertThrows(IllegalArgumentException.class, () -> grid.around(at(0, 0, 0), -1));
        assertThrows(IllegalArgumentException.class, () -> grid.around(at(0, 0, 0), GalaxyGrid.MAX_RADIUS + 1));
        for (double size : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new GalaxyGrid(size), "size " + size);
        }
    }

    @Test
    void aPositionTooFarForTheGridIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> grid.cellAt(at(1e300, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> new GalaxyGrid(1e300).origin(new GalaxyCell(1_000_000_000_000L, 0, 0)));
    }

    @Test
    void cellsKeepTheirOrderAndTheirWrittenForm() {
        Set<GalaxyCell> sorted = new java.util.TreeSet<>(List.of(new GalaxyCell(1, 0, 0), new GalaxyCell(0, 5, 0),
                new GalaxyCell(0, 0, 9), new GalaxyCell(-1, 9, 9)));
        assertEquals(List.of(new GalaxyCell(-1, 9, 9), new GalaxyCell(0, 0, 9), new GalaxyCell(0, 5, 0),
                new GalaxyCell(1, 0, 0)), List.copyOf(sorted));
        for (GalaxyCell cell : sorted) {
            assertEquals(cell, GalaxyCell.parse(cell.key()));
        }
        assertEquals("-3_4_0", new GalaxyCell(-3, 4, 0).key());
        for (String bad : new String[] {"", "1_2", "1_2_3_4", "a_b_c", "1__3", "1.5_2_3"}) {
            assertThrows(IllegalArgumentException.class, () -> GalaxyCell.parse(bad), "'" + bad + "'");
        }
    }
}
