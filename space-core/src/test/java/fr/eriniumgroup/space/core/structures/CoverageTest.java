package fr.eriniumgroup.space.core.structures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class CoverageTest {
    private static long volume(List<Box> boxes) {
        long total = 0;
        for (Box box : boxes) {
            total += (long) (box.maxX() - box.minX() + 1) * (box.maxY() - box.minY() + 1) * (box.maxZ() - box.minZ() + 1);
        }
        return total;
    }

    @Test
    void aZoneNothingCoversStaysWhole() {
        Box zone = new Box(0, 0, 0, 9, 9, 9);
        assertEquals(List.of(zone), Coverage.uncovered(zone, List.of()));
        assertEquals(List.of(zone), Coverage.uncovered(zone, List.of(new Box(20, 0, 0, 30, 9, 9))));
    }

    @Test
    void aZoneInsideACoverIsFullyCovered() {
        assertTrue(Coverage.uncovered(new Box(2, 2, 2, 5, 5, 5), List.of(new Box(0, 0, 0, 9, 9, 9))).isEmpty());
        assertTrue(Coverage.uncovered(new Box(0, 0, 0, 9, 9, 9), List.of(new Box(0, 0, 0, 9, 9, 9))).isEmpty());
    }

    @Test
    void twoHalvesCoverTheWhole() {
        Box zone = new Box(0, 0, 0, 9, 9, 9);
        assertTrue(Coverage.uncovered(zone, List.of(new Box(0, 0, 0, 4, 9, 9), new Box(5, 0, 0, 9, 9, 9))).isEmpty());
    }

    @Test
    void aGapBetweenTwoCoversIsFound() {
        Box zone = new Box(0, 0, 0, 9, 9, 9);
        List<Box> left = Coverage.uncovered(zone, List.of(new Box(0, 0, 0, 3, 9, 9), new Box(6, 0, 0, 9, 9, 9)));
        assertEquals(2L * 10 * 10, volume(left));
        assertTrue(left.stream().allMatch(box -> box.minX() >= 4 && box.maxX() <= 5));
    }

    @Test
    void theRemainsNeverOverlapAndNeverTouchACover() {
        Random random = new Random(7);
        for (int round = 0; round < 300; round++) {
            Box zone = box(random, 0, 8);
            java.util.ArrayList<Box> covers = new java.util.ArrayList<>();
            for (int i = random.nextInt(5); i > 0; i--) {
                covers.add(box(random, -2, 10));
            }
            List<Box> remains = Coverage.uncovered(zone, covers);
            long brute = 0;
            for (int x = zone.minX(); x <= zone.maxX(); x++) {
                for (int y = zone.minY(); y <= zone.maxY(); y++) {
                    for (int z = zone.minZ(); z <= zone.maxZ(); z++) {
                        boolean covered = false;
                        for (Box cover : covers) {
                            covered |= cover.contains(x, y, z);
                        }
                        int inRemains = 0;
                        for (Box remain : remains) {
                            inRemains += remain.contains(x, y, z) ? 1 : 0;
                        }
                        assertEquals(covered ? 0 : 1, inRemains, "round " + round + " at " + x + "," + y + "," + z);
                        brute += covered ? 0 : 1;
                    }
                }
            }
            assertEquals(brute, volume(remains), "round " + round);
        }
    }

    private static Box box(Random random, int low, int high) {
        int x = low + random.nextInt(high - low);
        int y = low + random.nextInt(high - low);
        int z = low + random.nextInt(high - low);
        return new Box(x, y, z, x + random.nextInt(6), y + random.nextInt(6), z + random.nextInt(6));
    }
}
