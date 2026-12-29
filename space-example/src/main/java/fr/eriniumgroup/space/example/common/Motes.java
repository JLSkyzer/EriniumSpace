package fr.eriniumgroup.space.example.common;

/** La taille et l'éclat d'une poussière selon sa distance. Sans Minecraft, pour s'essayer sans jeu. */
public final class Motes {
    private Motes() {
    }

    /** {@return le demi-angle sous lequel on la dessine, en radians} */
    public static double angle(double distance) {
        return Math.min(0.006, 0.24 / distance);
    }

    /** {@return son éclat, de 0 au bord du champ de poussière à 1} */
    public static double light(double distance, double range) {
        return Math.max(0, Math.min(1, 1.2 * (1 - distance / range)));
    }
}
