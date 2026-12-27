package fr.eriniumgroup.space.core.generation;

/**
 * Une cellule de la grille de la galaxie, par ses indices : la cellule {@code (0, 0, 0)} commence au centre de la
 * galaxie et s'étend vers les coordonnées positives.
 *
 * @param x l'indice vers l'est
 * @param y l'indice vers le haut
 * @param z l'indice vers le sud
 */
public record GalaxyCell(long x, long y, long z) implements Comparable<GalaxyCell> {

    /**
     * {@return les indices écrits {@code x_y_z}, avec des tirets pour les négatifs : de quoi servir dans un chemin
     * d'identifiant}
     */
    public String key() {
        return x + "_" + y + "_" + z;
    }

    /**
     * {@return la cellule écrite par {@link #key()}}
     *
     * @param key le texte, par exemple {@code -3_4_0}
     * @throws IllegalArgumentException si ce n'est pas trois entiers séparés par des {@code _}
     */
    public static GalaxyCell parse(String key) {
        String[] parts = key.split("_", -1);
        // Un négatif s'écrit « -3 » : le tiret n'est pas un séparateur, le souligné est le seul.
        if (parts.length != 3) {
            throw new IllegalArgumentException("a cell is written x_y_z, not '" + key + "'");
        }
        try {
            return new GalaxyCell(Long.parseLong(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2]));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("a cell is written x_y_z, not '" + key + "'", e);
        }
    }

    @Override
    public int compareTo(GalaxyCell other) {
        int byX = Long.compare(x, other.x);
        if (byX != 0) {
            return byX;
        }
        int byY = Long.compare(y, other.y);
        return byY != 0 ? byY : Long.compare(z, other.z);
    }
}
