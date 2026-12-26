package fr.eriniumgroup.space.core.blueprint;

import java.util.Objects;

/**
 * Un retournement puis une rotation d'un plan autour de l'axe vertical, comme la pose d'une structure de Minecraft les
 * fait : d'abord le {@link Mirror}, ensuite {@code quarterTurns} quarts de tour dans le sens des aiguilles d'une montre vus
 * d'en haut. Il ne parle que de places : ce que devient un bloc qui a une direction (une porte, un escalier) est l'affaire
 * du moteur de jeu.
 *
 * <p>Les places entières sont celles des blocs ; les places à virgule celles des entités, dans la boîte du plan (de 0 à la
 * taille). Un point au centre d'un bloc reste au centre de son bloc, donc une ancre reste sur le sien.
 */
public final class Transform {
    /** Ni retournement ni rotation. */
    public static final Transform NONE = new Transform(0, Mirror.NONE);

    private final int quarterTurns;
    private final Mirror mirror;

    /**
     * Un retournement puis une rotation.
     *
     * @param quarterTurns le nombre de quarts de tour, dans le sens des aiguilles d'une montre vus d'en haut ; tout entier
     *                     est accepté (4 vaut 0, −1 vaut 3)
     * @param mirror       le retournement, fait avant
     */
    public Transform(int quarterTurns, Mirror mirror) {
        this.quarterTurns = Math.floorMod(quarterTurns, 4);
        this.mirror = Objects.requireNonNull(mirror, "mirror");
    }

    /** {@return le nombre de quarts de tour, de 0 à 3} */
    public int quarterTurns() {
        return quarterTurns;
    }

    /** {@return le retournement} */
    public Mirror mirror() {
        return mirror;
    }

    /** {@return vrai si la rotation échange la largeur et la profondeur} */
    public boolean swapsAxes() {
        return (quarterTurns & 1) == 1;
    }

    /**
     * {@return la taille d'un plan une fois transformé : {@code [largeur, hauteur, profondeur]}}
     *
     * @param blueprint le plan
     */
    public int[] size(Blueprint blueprint) {
        return size(blueprint.sizeX(), blueprint.sizeY(), blueprint.sizeZ());
    }

    /**
     * {@return la taille d'une boîte une fois transformée : {@code [largeur, hauteur, profondeur]}}
     *
     * @param sizeX largeur
     * @param sizeY hauteur
     * @param sizeZ profondeur
     */
    public int[] size(int sizeX, int sizeY, int sizeZ) {
        return swapsAxes() ? new int[] {sizeZ, sizeY, sizeX} : new int[] {sizeX, sizeY, sizeZ};
    }

    /**
     * {@return la place d'un bloc après la transformation, dans la boîte transformée}
     *
     * @param blueprint le plan
     * @param x         x du bloc dans le plan
     * @param y         y du bloc dans le plan
     * @param z         z du bloc dans le plan
     */
    public int[] apply(Blueprint blueprint, int x, int y, int z) {
        return apply(blueprint.sizeX(), blueprint.sizeY(), blueprint.sizeZ(), x, y, z);
    }

    /**
     * {@return la place d'un bloc d'une boîte de cette taille après la transformation} Les arguments ne sont pas vérifiés :
     * une place hors de la boîte reste hors de la boîte transformée.
     *
     * @param sizeX largeur de la boîte
     * @param sizeY hauteur
     * @param sizeZ profondeur
     * @param x     x du bloc
     * @param y     y du bloc
     * @param z     z du bloc
     */
    public int[] apply(int sizeX, int sizeY, int sizeZ, int x, int y, int z) {
        int mx = mirror == Mirror.FRONT_BACK ? sizeX - 1 - x : x;
        int mz = mirror == Mirror.LEFT_RIGHT ? sizeZ - 1 - z : z;
        return switch (quarterTurns) {
            case 1 -> new int[] {sizeZ - 1 - mz, y, mx};
            case 2 -> new int[] {sizeX - 1 - mx, y, sizeZ - 1 - mz};
            case 3 -> new int[] {mz, y, sizeX - 1 - mx};
            default -> new int[] {mx, y, mz};
        };
    }

    /**
     * {@return la place d'un point du plan après la transformation, dans la boîte transformée}
     *
     * @param blueprint le plan
     * @param x         x du point, en blocs depuis le coin du plan
     * @param y         y du point
     * @param z         z du point
     */
    public double[] apply(Blueprint blueprint, double x, double y, double z) {
        return apply(blueprint.sizeX(), blueprint.sizeY(), blueprint.sizeZ(), x, y, z);
    }

    /**
     * {@return la place d'un point d'une boîte de cette taille après la transformation}
     *
     * @param sizeX largeur de la boîte
     * @param sizeY hauteur
     * @param sizeZ profondeur
     * @param x     x du point, en blocs depuis le coin de la boîte
     * @param y     y du point
     * @param z     z du point
     */
    public double[] apply(int sizeX, int sizeY, int sizeZ, double x, double y, double z) {
        double mx = mirror == Mirror.FRONT_BACK ? sizeX - x : x;
        double mz = mirror == Mirror.LEFT_RIGHT ? sizeZ - z : z;
        return switch (quarterTurns) {
            case 1 -> new double[] {sizeZ - mz, y, mx};
            case 2 -> new double[] {sizeX - mx, y, sizeZ - mz};
            case 3 -> new double[] {mz, y, sizeX - mx};
            default -> new double[] {mx, y, mz};
        };
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Transform that && quarterTurns == that.quarterTurns && mirror == that.mirror;
    }

    @Override
    public int hashCode() {
        return 31 * quarterTurns + mirror.hashCode();
    }

    @Override
    public String toString() {
        return "Transform[" + quarterTurns + " quarter turn(s), " + mirror + "]";
    }
}
