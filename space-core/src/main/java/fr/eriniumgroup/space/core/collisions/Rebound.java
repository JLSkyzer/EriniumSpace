package fr.eriniumgroup.space.core.collisions;

import fr.eriniumgroup.space.core.coordinates.Vec3d;

/**
 * Ce que deviennent deux choses qui rebondissent l'une sur l'autre, sans frottement.
 *
 * @param first   la vitesse de la première après
 * @param second  celle de la seconde
 * @param impulse l'impulsion reçue par la première le long de la normale, et par la seconde en sens inverse ; nulle si
 *                elles s'éloignaient déjà
 */
public record Rebound(Vec3d first, Vec3d second, double impulse) {

    /**
     * @param firstMass   sa masse, infinie si rien ne la fait bouger
     * @param secondMass  de même ; l'une des deux au moins est finie
     * @param normal      de longueur un, de la seconde vers la première
     * @param restitution la part de la vitesse d'approche qui leur reste
     */
    public static Rebound of(Vec3d first, double firstMass, Vec3d second, double secondMass, Vec3d normal,
            double restitution) {
        double closing = -first.minus(second).dot(normal);
        double lightness = 1 / firstMass + 1 / secondMass;
        if (!(closing > 0) || !(lightness > 0)) {
            return new Rebound(first, second, 0);
        }
        double impulse = (1 + restitution) * closing / lightness;
        return new Rebound(first.plus(normal.scale(impulse / firstMass)), second.minus(normal.scale(impulse / secondMass)),
                impulse);
    }

    /** {@return l'énergie d'une rencontre à cette vitesse, en joules} Une masse infinie est celle de ce qui ne bouge pas. */
    public static double energy(double firstMass, double secondMass, double speed) {
        return 0.5 / (1 / firstMass + 1 / secondMass) * speed * speed;
    }
}
