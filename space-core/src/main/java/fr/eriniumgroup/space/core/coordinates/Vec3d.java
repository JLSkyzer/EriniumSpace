package fr.eriniumgroup.space.core.coordinates;

/**
 * Vecteur en double précision : déplacements, vitesses, positions relatives à un repère proche.
 *
 * @param x composante vers l'est
 * @param y composante vers le haut
 * @param z composante vers le sud
 */
public record Vec3d(double x, double y, double z) {
    /** Le vecteur nul. */
    public static final Vec3d ZERO = new Vec3d(0, 0, 0);

    /**
     * {@return la somme des deux vecteurs}
     *
     * @param o le vecteur ajouté
     */
    public Vec3d plus(Vec3d o) {
        return new Vec3d(x + o.x, y + o.y, z + o.z);
    }

    /**
     * {@return ce vecteur moins l'autre}
     *
     * @param o le vecteur retiré
     */
    public Vec3d minus(Vec3d o) {
        return new Vec3d(x - o.x, y - o.y, z - o.z);
    }

    /**
     * {@return ce vecteur multiplié}
     *
     * @param factor le facteur
     */
    public Vec3d scale(double factor) {
        return new Vec3d(x * factor, y * factor, z * factor);
    }

    /**
     * {@return le produit scalaire}
     *
     * @param o l'autre vecteur
     */
    public double dot(Vec3d o) {
        return x * o.x + y * o.y + z * o.z;
    }

    /**
     * {@return le produit vectoriel de ce vecteur par l'autre}
     *
     * @param o l'autre vecteur
     */
    public Vec3d cross(Vec3d o) {
        return new Vec3d(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x);
    }

    /** {@return sa longueur} */
    public double length() {
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** {@return {@code true} si aucune composante n'est infinie ou indéfinie} */
    public boolean isFinite() {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }
}
