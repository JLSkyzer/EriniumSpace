package fr.eriniumgroup.space.core.environment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A set of unit cells, written as runs along x: compact for rooms, and the same set is always written the same way.
 * Immutable.
 */
public final class CellSet {

    /** The row of a run: the cells of one y and one z. */
    private record Row(int y, int z) {
    }

    /** For each row, ordered by y then z: the starts and ends (excluded) of its runs, ordered, never touching. */
    private final Map<Row, int[]> rows;
    private final int size;
    private final double radius;

    private CellSet(Map<Row, int[]> rows) {
        this.rows = rows;
        long cells = 0;
        double farthest = 0;
        for (Map.Entry<Row, int[]> row : rows.entrySet()) {
            int[] bounds = row.getValue();
            double y = Math.abs((double) row.getKey().y()) + 0.5;
            double z = Math.abs((double) row.getKey().z()) + 0.5;
            for (int i = 0; i < bounds.length; i += 2) {
                cells += (long) bounds[i + 1] - bounds[i];
                double x = Math.max(Math.abs((double) bounds[i]), Math.abs((double) bounds[i + 1] - 1)) + 0.5;
                farthest = Math.max(farthest, x * x + y * y + z * z);
            }
        }
        this.size = (int) cells;
        this.radius = Math.sqrt(farthest);
    }

    /**
     * {@return the set of these cells}
     *
     * @param cells the cells, in any order, repeated ones counting once
     */
    public static CellSet of(Collection<VolumeScan.Cell> cells) {
        List<VolumeScan.Cell> ordered = new ArrayList<>(cells);
        ordered.sort(Comparator.comparingInt(VolumeScan.Cell::y).thenComparingInt(VolumeScan.Cell::z)
                .thenComparingInt(VolumeScan.Cell::x));
        Map<Row, List<int[]>> runs = new LinkedHashMap<>();
        for (VolumeScan.Cell cell : ordered) {
            List<int[]> row = runs.computeIfAbsent(new Row(cell.y(), cell.z()), key -> new ArrayList<>());
            int[] last = row.isEmpty() ? null : row.get(row.size() - 1);
            if (last == null || cell.x() > last[1]) {
                row.add(new int[] {cell.x(), cell.x() + 1});
            } else {
                last[1] = Math.max(last[1], cell.x() + 1);
            }
        }
        return new CellSet(flat(runs));
    }

    /**
     * {@return the set written by {@link #runs()}}
     *
     * @param runs     quadruples {@code x, y, z, length}: {@code length} cells from {@code x} upwards
     * @param maxCells the most cells to accept
     * @throws IllegalArgumentException if the list is not made of quadruples with a positive length, holds more cells
     *                                  than accepted or holds a cell twice
     */
    public static CellSet read(int[] runs, int maxCells) {
        if (runs.length % 4 != 0) {
            throw new IllegalArgumentException("runs of cells are quadruples x, y, z, length");
        }
        long cells = 0;
        Map<Row, List<int[]>> rows = new LinkedHashMap<>();
        for (int i = 0; i < runs.length; i += 4) {
            int length = runs[i + 3];
            cells += length;
            if (length <= 0 || cells > maxCells || (long) runs[i] + length > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("a set of at most " + maxCells + " cells in runs of positive length");
            }
            rows.computeIfAbsent(new Row(runs[i + 1], runs[i + 2]), key -> new ArrayList<>())
                    .add(new int[] {runs[i], runs[i] + length});
        }
        Map<Row, List<int[]>> ordered = new LinkedHashMap<>();
        rows.keySet().stream().sorted(Comparator.comparingInt(Row::y).thenComparingInt(Row::z)).forEach(row -> {
            List<int[]> said = rows.get(row);
            said.sort(Comparator.comparingInt(run -> run[0]));
            List<int[]> joined = new ArrayList<>();
            for (int[] run : said) {
                int[] last = joined.isEmpty() ? null : joined.get(joined.size() - 1);
                if (last != null && run[0] < last[1]) {
                    throw new IllegalArgumentException("runs of cells must not overlap");
                }
                if (last != null && run[0] == last[1]) {
                    last[1] = run[1];
                } else {
                    joined.add(run);
                }
            }
            ordered.put(row, joined);
        });
        return new CellSet(flat(ordered));
    }

    private static Map<Row, int[]> flat(Map<Row, List<int[]>> runs) {
        Map<Row, int[]> rows = new LinkedHashMap<>();
        runs.forEach((row, list) -> {
            int[] bounds = new int[list.size() * 2];
            for (int i = 0; i < list.size(); i++) {
                bounds[2 * i] = list.get(i)[0];
                bounds[2 * i + 1] = list.get(i)[1];
            }
            rows.put(row, bounds);
        });
        return rows;
    }

    /** {@return the cells as quadruples {@code x, y, z, length}, ordered by y, then z, then x} */
    public int[] runs() {
        List<Integer> runs = new ArrayList<>();
        rows.forEach((row, bounds) -> {
            for (int i = 0; i < bounds.length; i += 2) {
                runs.add(bounds[i]);
                runs.add(row.y());
                runs.add(row.z());
                runs.add(bounds[i + 1] - bounds[i]);
            }
        });
        return runs.stream().mapToInt(Integer::intValue).toArray();
    }

    /** {@return how many cells there are} */
    public int size() {
        return size;
    }

    /**
     * {@return whether this cell is in the set}
     *
     * @param x the cell
     * @param y the cell
     * @param z the cell
     */
    public boolean contains(int x, int y, int z) {
        int[] bounds = rows.get(new Row(y, z));
        if (bounds == null) {
            return false;
        }
        // Starts and ends alternate and only increase: a cell is inside when an odd number of them is at or before it.
        int at = Arrays.binarySearch(bounds, x);
        int before = at >= 0 ? at + 1 : -at - 1;
        return before % 2 == 1;
    }

    /** {@return the radius of a sphere around the centre of the cell (0, 0, 0) holding every cell whole} */
    public double boundingRadius() {
        return radius;
    }
}
