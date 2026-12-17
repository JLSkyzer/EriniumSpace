package fr.eriniumgroup.space.core.stations;

/**
 * Découpage de la dimension spatiale en parcelles. La case 0, à l'origine, est réservée ; les suivantes s'enroulent
 * en spirale carrée autour d'elle. La limite d'une parcelle est logique : aucun bloc ne la matérialise.
 */
public final class Parcels {
    public static final int SPACING = 4096;
    public static final int SIZE = 512;
    public static final int MIN_Y = 0;
    public static final int HEIGHT = 256;
    public static final int DOCK_Y = 96;
    public static final int DOCK_RADIUS = 3;

    private Parcels() {
    }

    public static int centerX(int index) {
        return cellOf(index)[0] * SPACING;
    }

    public static int centerZ(int index) {
        return cellOf(index)[1] * SPACING;
    }

    /** La case qui couvre ce point, qu'il soit ou non dans les limites de la parcelle. */
    public static int indexAt(int x, int z) {
        int cellX = Math.floorDiv(x + SPACING / 2, SPACING);
        int cellZ = Math.floorDiv(z + SPACING / 2, SPACING);
        int ring = Math.max(Math.abs(cellX), Math.abs(cellZ));
        if (ring == 0) {
            return 0;
        }
        int offset;
        if (cellX == ring && cellZ > -ring) {
            offset = cellZ + ring - 1;
        } else if (cellZ == ring) {
            offset = 2 * ring + (ring - 1 - cellX);
        } else if (cellX == -ring) {
            offset = 4 * ring + (ring - 1 - cellZ);
        } else {
            offset = 6 * ring + (cellX + ring - 1);
        }
        return (2 * ring - 1) * (2 * ring - 1) + offset;
    }

    private static int[] cellOf(int index) {
        if (index < 0) {
            throw new IllegalArgumentException("negative parcel " + index);
        }
        if (index == 0) {
            return new int[] {0, 0};
        }
        int ring = (int) ((Math.sqrt(index) + 1) / 2);
        int offset = index - (2 * ring - 1) * (2 * ring - 1);
        int side = offset / (2 * ring);
        int step = offset % (2 * ring);
        return switch (side) {
            case 0 -> new int[] {ring, step - ring + 1};
            case 1 -> new int[] {ring - 1 - step, ring};
            case 2 -> new int[] {-ring, ring - 1 - step};
            default -> new int[] {step - ring + 1, -ring};
        };
    }

    public static boolean contains(int index, int x, int y, int z) {
        int dx = x - centerX(index);
        int dz = z - centerZ(index);
        return dx >= -SIZE / 2 && dx < SIZE / 2 && dz >= -SIZE / 2 && dz < SIZE / 2
                && y >= MIN_Y && y < MIN_Y + HEIGHT;
    }

    /** Le plancher du quai et les deux blocs d'air au-dessus : on n'y casse et n'y pose rien. */
    public static boolean isDock(int index, int x, int y, int z) {
        return Math.abs(x - centerX(index)) <= DOCK_RADIUS && Math.abs(z - centerZ(index)) <= DOCK_RADIUS
                && y >= DOCK_Y && y <= DOCK_Y + 2;
    }
}
