package fr.eriniumgroup.space.core.coordinates;

/**
 * Place d'un système dans la galaxie, en années-lumière.
 *
 * @param x vers l'est
 * @param y vers le haut
 * @param z vers le sud
 */
public record GalacticPos(double x, double y, double z) {
    /** Le centre du repère. */
    public static final GalacticPos ORIGIN = new GalacticPos(0, 0, 0);

    /**
     * Refuse une coordonnée infinie ou indéfinie.
     *
     * @param x vers l'est
     * @param y vers le haut
     * @param z vers le sud
     * @throws IllegalArgumentException dans ce cas
     */
    public GalacticPos {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("a galactic position must be finite");
        }
    }

    /**
     * {@return la distance en années-lumière}
     *
     * @param other l'autre place
     */
    public double distanceTo(GalacticPos other) {
        return new Vec3d(x - other.x, y - other.y, z - other.z).length();
    }
}
