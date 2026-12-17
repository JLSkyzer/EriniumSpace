package fr.eriniumgroup.space.core.coordinates;

/**
 * Pavé de blocs d'une dimension, bornes comprises.
 *
 * @param minX plus petit x compris
 * @param minY plus petit y compris
 * @param minZ plus petit z compris
 * @param maxX plus grand x compris
 * @param maxY plus grand y compris
 * @param maxZ plus grand z compris
 */
public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    /** Tout ce qu'un monde de Minecraft peut contenir. */
    public static final Box WORLD = new Box(-30_000_000, -2032, -30_000_000, 29_999_999, 2031, 29_999_999);

    /**
     * Vérifie l'ordre des bornes.
     *
     * @param minX plus petit x compris
     * @param minY plus petit y compris
     * @param minZ plus petit z compris
     * @param maxX plus grand x compris
     * @param maxY plus grand y compris
     * @param maxZ plus grand z compris
     * @throws IllegalArgumentException si une borne basse dépasse la borne haute
     */
    public Box {
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException("empty box: a minimum is above its maximum");
        }
    }

    /**
     * {@return le pavé qui a ces deux blocs pour coins opposés}
     *
     * @param x1 x du premier coin
     * @param y1 y du premier coin
     * @param z1 z du premier coin
     * @param x2 x du second coin
     * @param y2 y du second coin
     * @param z2 z du second coin
     */
    public static Box between(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Box(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2), Math.max(x1, x2), Math.max(y1, y2),
                Math.max(z1, z2));
    }

    /**
     * {@return {@code true} si le bloc est dedans}
     *
     * @param x x du bloc
     * @param y y du bloc
     * @param z z du bloc
     */
    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /**
     * {@return {@code true} si cette colonne de blocs traverse le pavé}
     *
     * @param x x du bloc
     * @param z z du bloc
     */
    public boolean containsColumn(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    /**
     * {@return {@code true} si les deux pavés ont un bloc commun}
     *
     * @param other l'autre pavé
     */
    public boolean intersects(Box other) {
        return minX <= other.maxX && maxX >= other.minX && minY <= other.maxY && maxY >= other.minY
                && minZ <= other.maxZ && maxZ >= other.minZ;
    }
}
