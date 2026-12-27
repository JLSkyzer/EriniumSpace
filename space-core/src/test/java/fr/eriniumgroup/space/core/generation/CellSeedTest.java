package fr.eriniumgroup.space.core.generation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import java.util.HashSet;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class CellSeedTest {
    private static final GalaxyCell ORIGIN = new GalaxyCell(0, 0, 0);

    @Test
    void theSameInputsGiveTheSameSeed() {
        assertEquals(CellSeed.of(12345, new GalaxyCell(3, -4, 5)), CellSeed.of(12345, new GalaxyCell(3, -4, 5)));
    }

    @Test
    void theValueIsFixedForeverBecauseABodyKeepsItsTerrainByIt() {
        // Valeurs relevées une fois ; les changer change tous les astres engendrés dans tous les mondes.
        assertEquals(3121269891725304980L, CellSeed.of(12345, ORIGIN));
        assertEquals(-6964509251005972928L, CellSeed.of(12345, new GalaxyCell(1, 0, 0)));
        assertEquals(1318979045558544124L, CellSeed.of(12345, new GalaxyCell(0, 1, 0)));
        assertEquals(3658561932784287763L, CellSeed.of(12345, new GalaxyCell(1, 1, 0)));
        assertEquals(-5824983567290963708L, CellSeed.of(12345, new GalaxyCell(-3, 4, 7)));
    }

    @Test
    void neighbouringCellsAndOtherUniversesGiveOtherSeeds() {
        assertNotEquals(CellSeed.of(1, ORIGIN), CellSeed.of(2, ORIGIN));
        Set<Long> seen = new HashSet<>();
        for (GalaxyCell cell : new GalaxyGrid(1).around(ORIGIN, 10)) {
            assertTrue(seen.add(CellSeed.of(99, cell)), "collision at " + cell);
        }
        assertEquals(21 * 21 * 21, seen.size());
        assertNotEquals(CellSeed.of(5, new GalaxyCell(1, 0, 0)), CellSeed.of(5, new GalaxyCell(0, 1, 0)),
                "the axes are not interchangeable");
        assertNotEquals(CellSeed.of(5, new GalaxyCell(0, 1, 0)), CellSeed.of(5, new GalaxyCell(0, 0, 1)));
    }

    @Test
    void aContextKnowsItsCellAndNamesWhatItMakes() {
        GalaxyGrid grid = new GalaxyGrid(20);
        GalaxyCell cell = new GalaxyCell(-3, 4, 0);
        GenerationContext context = GenerationContext.of("mymod", 12345, grid, cell);
        assertEquals(cell, context.cell());
        assertEquals(CellSeed.of(12345, cell), context.seed());
        assertEquals(20, context.cellLightYears());
        assertEquals(new GalacticPos(-60, 80, 0), context.origin());
        assertEquals(Id.parse("mymod:gen/-3_4_0/star"), context.id("star"));
        assertEquals(Id.parse("mymod:gen/-3_4_0/planet_2/moon"), context.id("planet_2/moon"));
        assertThrows(IllegalArgumentException.class, () -> context.id("Bad Name"));
    }

    @Test
    void aContextRefusesANamespaceThatCouldNeverNameAnything() {
        assertThrows(IllegalArgumentException.class,
                () -> GenerationContext.of("Bad NS", 1, new GalaxyGrid(20), ORIGIN));
    }

    @Test
    void theRandomSourceStartsFromTheSeedAndIsTheSameInstanceEveryTime() {
        GalaxyGrid grid = new GalaxyGrid(20);
        GenerationContext one = GenerationContext.of("t", 7, grid, new GalaxyCell(2, 2, 2));
        GenerationContext again = GenerationContext.of("t", 7, grid, new GalaxyCell(2, 2, 2));
        GenerationContext other = GenerationContext.of("t", 7, grid, new GalaxyCell(2, 2, 3));
        assertSame(one.random(), one.random());
        SplittableRandom reference = new SplittableRandom(one.seed());
        for (int i = 0; i < 10; i++) {
            long expected = reference.nextLong();
            assertEquals(expected, one.random().nextLong());
            assertEquals(expected, again.random().nextLong());
        }
        assertNotEquals(new SplittableRandom(one.seed()).nextLong(), other.random().nextLong());
    }
}
