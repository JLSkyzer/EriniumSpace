package fr.eriniumgroup.space.core.environment;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VolumeScanTest {

    /** Solid cells stop the air on all their faces; a panel only on one. Outside the field is the open place. */
    private static final class Grid implements AirtightRule {
        private final Set<VolumeScan.Cell> solid = new HashSet<>();
        private final Set<List<Object>> panels = new HashSet<>();

        /** The shell of a box whose inside spans {@code from..to} on every axis. */
        Grid box(int from, int to) {
            for (int x = from - 1; x <= to + 1; x++) {
                for (int y = from - 1; y <= to + 1; y++) {
                    for (int z = from - 1; z <= to + 1; z++) {
                        if (x == from - 1 || x == to + 1 || y == from - 1 || y == to + 1 || z == from - 1
                                || z == to + 1) {
                            solid.add(new VolumeScan.Cell(x, y, z));
                        }
                    }
                }
            }
            return this;
        }

        @Override
        public boolean isAirtight(int x, int y, int z, VolumeScan.Face face) {
            VolumeScan.Cell cell = new VolumeScan.Cell(x, y, z);
            return solid.contains(cell) || panels.contains(List.of(cell, face));
        }

        VolumeScan.Result scan(int x, int y, int z, int maxCells) {
            return VolumeScan.scan(this, at -> Math.abs(at.x()) > 20 || Math.abs(at.y()) > 20 || Math.abs(at.z()) > 20,
                    new VolumeScan.Cell(x, y, z), maxCells);
        }
    }

    @Test
    void aClosedBoxIsSealed() {
        VolumeScan.Result result = new Grid().box(0, 2).scan(1, 1, 1, 1000);
        assertTrue(result.sealed(), "sealed");
        assertEquals(27, result.cells().size());
        assertEquals(List.of(), result.leaks());
    }

    @Test
    void aBoxAsBigAsTheLimitIsSealed() {
        assertTrue(new Grid().box(0, 2).scan(1, 1, 1, 27).sealed());
    }

    @Test
    void aSingleHoleIsALeakAndIsReported() {
        Grid grid = new Grid().box(0, 2);
        grid.solid.remove(new VolumeScan.Cell(3, 1, 1));
        VolumeScan.Result result = VolumeScan.scan(grid, at -> at.x() > 3, new VolumeScan.Cell(1, 1, 1), 1000);
        assertFalse(result.sealed(), "sealed");
        assertEquals(List.of(new VolumeScan.Cell(4, 1, 1)), result.leaks());
        assertEquals(28, result.cells().size(), "the inside and the hole");
    }

    @Test
    void aVolumeAboveTheLimitIsNotSealed() {
        VolumeScan.Result result = new Grid().box(0, 9).scan(5, 5, 5, 100);
        assertFalse(result.sealed(), "sealed");
        assertEquals(1, result.leaks().size());
        assertEquals(100, result.cells().size() + 0, "cells reached before stopping");
        assertTrue(result.visited() <= 101, "visited " + result.visited());
    }

    @Test
    void anOpenVolumeToVacuumIsNotSealed() {
        Grid grid = new Grid().box(0, 2);
        for (int x = 0; x <= 2; x++) {
            for (int z = 0; z <= 2; z++) {
                grid.solid.remove(new VolumeScan.Cell(x, 3, z));
            }
        }
        VolumeScan.Result result = VolumeScan.scan(grid, at -> at.y() > 2, new VolumeScan.Cell(1, 1, 1), 1000);
        assertFalse(result.sealed(), "sealed");
        assertEquals(9, result.leaks().size());
        assertTrue(result.visited() <= 36, "visited " + result.visited());
    }

    @Test
    void theLeaksAreBounded() {
        VolumeScan.Result result = VolumeScan.scan((x, y, z, face) -> false, at -> at.y() > 0,
                new VolumeScan.Cell(0, 0, 0), 100_000);
        assertFalse(result.sealed(), "sealed");
        assertEquals(VolumeScan.MAX_LEAKS, result.leaks().size());
    }

    @Test
    void aStartInTheOpenIsALeakAtOnce() {
        VolumeScan.Result result = VolumeScan.scan((x, y, z, face) -> false, at -> true,
                new VolumeScan.Cell(0, 0, 0), 100);
        assertFalse(result.sealed(), "sealed");
        assertEquals(List.of(new VolumeScan.Cell(0, 0, 0)), result.leaks());
        assertEquals(1, result.visited());
    }

    @Test
    void aFaceStopsTheAirFromBothSides() {
        Grid grid = new Grid().box(0, 2);
        grid.solid.remove(new VolumeScan.Cell(3, 1, 1));
        // A door standing in the hole, closed on its outer face: the air reaches it and stops there.
        grid.panels.add(List.of(new VolumeScan.Cell(3, 1, 1), VolumeScan.Face.EAST));
        VolumeScan.Result outer = grid.scan(1, 1, 1, 1000);
        assertTrue(outer.sealed(), "closed on the outer face");
        assertEquals(28, outer.cells().size());
        // Closed on its inner face: the air never enters the cell.
        grid.panels.clear();
        grid.panels.add(List.of(new VolumeScan.Cell(3, 1, 1), VolumeScan.Face.WEST));
        VolumeScan.Result inner = grid.scan(1, 1, 1, 1000);
        assertTrue(inner.sealed(), "closed on the inner face");
        assertEquals(27, inner.cells().size());
    }

    @Test
    void nestedVolumesAreIndependent() {
        Grid grid = new Grid().box(0, 8).box(3, 5);
        VolumeScan.Result inner = grid.scan(4, 4, 4, 1000);
        VolumeScan.Result outer = grid.scan(0, 0, 0, 1000);
        assertTrue(inner.sealed() && outer.sealed(), "both sealed");
        assertEquals(27, inner.cells().size());
        // 9^3 of the outer room, less the inner room and its shell (5^3).
        assertEquals(729 - 125, outer.cells().size());
        assertTrue(Collections.disjoint(inner.cells(), outer.cells()), "no cell in both");
    }

    @Test
    void theScanIsDeterministic() {
        Grid grid = new Grid().box(0, 4);
        grid.solid.remove(new VolumeScan.Cell(5, 1, 1));
        grid.solid.remove(new VolumeScan.Cell(-1, 3, 3));
        VolumeScan.Result first = grid.scan(2, 2, 2, 2000);
        VolumeScan.Result again = grid.scan(2, 2, 2, 2000);
        assertFalse(first.leaks().isEmpty(), "leaks");
        assertEquals(first.leaks(), again.leaks());
        assertEquals(first.cells(), again.cells());
    }

    @Test
    void cellsAreWrittenAsRunsAndReadBack() {
        List<VolumeScan.Cell> cells = new ArrayList<>(new Grid().box(0, 2).scan(1, 1, 1, 100).cells());
        cells.add(new VolumeScan.Cell(-4, 7, -2));
        Collections.reverse(cells);
        CellSet set = CellSet.of(cells);
        assertEquals(28, set.size());
        assertEquals(10 * 4, set.runs().length, "one run per row");
        CellSet read = CellSet.read(set.runs(), 28);
        assertArrayEquals(set.runs(), read.runs());
        assertEquals(28, read.size());
        for (VolumeScan.Cell cell : cells) {
            assertTrue(read.contains(cell.x(), cell.y(), cell.z()), cell.toString());
        }
        assertFalse(read.contains(3, 1, 1), "beyond a run");
        assertFalse(read.contains(-1, 1, 1), "before a run");
        assertFalse(read.contains(1, 3, 1), "a row without cells");
        // The farthest corner of the cell (-4, 7, -2) from the centre of the cell (0, 0, 0).
        assertEquals(Math.sqrt(4.5 * 4.5 + 7.5 * 7.5 + 2.5 * 2.5), set.boundingRadius(), 1e-9);
    }

    @Test
    void badRunsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> CellSet.read(new int[] {0, 0, 0}, 10));
        assertThrows(IllegalArgumentException.class, () -> CellSet.read(new int[] {0, 0, 0, 0}, 10));
        assertThrows(IllegalArgumentException.class, () -> CellSet.read(new int[] {0, 0, 0, 11}, 10));
        assertThrows(IllegalArgumentException.class,
                () -> CellSet.read(new int[] {0, 0, 0, 2_000_000_000, 0, 1, 0, 2_000_000_000}, 10));
        // Two runs over the same cells would count them twice.
        assertThrows(IllegalArgumentException.class, () -> CellSet.read(new int[] {0, 0, 0, 3, 2, 0, 0, 3}, 10));
    }
}
