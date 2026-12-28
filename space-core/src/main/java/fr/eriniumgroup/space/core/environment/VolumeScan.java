package fr.eriniumgroup.space.core.environment;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Finds the air that a cell is part of, on an abstract grid of unit cells: a bounded, breadth-first walk through the
 * faces that let air through. The same grid always gives the same cells and the same leaks, in the same order.
 */
public final class VolumeScan {

    /** How many leaks are reported at most: the walk stops there. */
    public static final int MAX_LEAKS = 32;

    /** The six faces of a cell. */
    public enum Face {
        /** Towards smaller y. */
        DOWN(0, -1, 0),
        /** Towards greater y. */
        UP(0, 1, 0),
        /** Towards smaller z. */
        NORTH(0, 0, -1),
        /** Towards greater z. */
        SOUTH(0, 0, 1),
        /** Towards smaller x. */
        WEST(-1, 0, 0),
        /** Towards greater x. */
        EAST(1, 0, 0);

        private final int x;
        private final int y;
        private final int z;

        Face(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /** {@return the face the neighbour on this side shows to this cell} */
        public Face opposite() {
            return values()[ordinal() ^ 1];
        }

        /**
         * {@return the neighbour of a cell on this side}
         *
         * @param cell the cell
         */
        public Cell of(Cell cell) {
            return new Cell(cell.x() + x, cell.y() + y, cell.z() + z);
        }
    }

    /**
     * A cell of the grid.
     *
     * @param x its column
     * @param y its height
     * @param z its row
     */
    public record Cell(int x, int y, int z) {
    }

    /**
     * What a walk found.
     *
     * @param sealed  whether the air has no way out and fits in the limit
     * @param cells   the cells holding that air, in the order they were reached
     * @param leaks   the open cells reached, or the first cell beyond the limit; empty when sealed
     * @param visited how many cells the walk looked into, never more than the limit plus the leaks
     */
    public record Result(boolean sealed, List<Cell> cells, List<Cell> leaks, int visited) {
    }

    private VolumeScan() {
    }

    /**
     * {@return the air around a cell}
     *
     * @param rule     which faces stop the air
     * @param outside  whether a cell is already the open place around: reaching one is a leak, and the walk does not go on
     *                 from it
     * @param inside   where the walk starts
     * @param maxCells the most cells a sealed volume may have
     */
    public static Result scan(AirtightRule rule, Predicate<Cell> outside, Cell inside, int maxCells) {
        if (outside.test(inside)) {
            return new Result(false, List.of(), List.of(inside), 1);
        }
        // The cells kept, in order: the list is also the queue of the walk.
        List<Cell> cells = new ArrayList<>();
        cells.add(inside);
        Set<Cell> seen = new HashSet<>();
        seen.add(inside);
        List<Cell> leaks = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            Cell cell = cells.get(i);
            for (Face face : Face.values()) {
                Cell next = face.of(cell);
                if (seen.contains(next) || rule.isAirtight(cell.x(), cell.y(), cell.z(), face)
                        || rule.isAirtight(next.x(), next.y(), next.z(), face.opposite())) {
                    continue;
                }
                seen.add(next);
                boolean open = outside.test(next);
                if (!open && cells.size() < maxCells) {
                    cells.add(next);
                    continue;
                }
                leaks.add(next);
                // Beyond the limit nothing is gained by going on: the volume is not sealed.
                if (!open || leaks.size() == MAX_LEAKS) {
                    return new Result(false, List.copyOf(cells), List.copyOf(leaks), seen.size());
                }
            }
        }
        return new Result(leaks.isEmpty(), List.copyOf(cells), List.copyOf(leaks), seen.size());
    }
}
