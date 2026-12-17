package fr.eriniumgroup.space.core.coordinates;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/**
 * Position dans un système, en mètres entiers. Un débordement lève une exception : une position qui boucle en silence
 * enverrait un objet à l'autre bout de l'univers.
 *
 * <p>Deux positions de systèmes différents ne se comparent pas en mètres : leur écart se mesure en années-lumière, par
 * l'univers.
 *
 * @param system le système stellaire
 * @param x      mètres vers l'est depuis l'origine du système
 * @param y      mètres vers le haut
 * @param z      mètres vers le sud
 */
public record SpacePos(Id system, long x, long y, long z) {

    /**
     * Refuse un système nul.
     *
     * @param system le système stellaire
     * @param x      mètres vers l'est depuis l'origine du système
     * @param y      mètres vers le haut
     * @param z      mètres vers le sud
     */
    public SpacePos {
        Objects.requireNonNull(system, "system");
    }

    /**
     * {@return l'origine d'un système}
     *
     * @param system le système
     */
    public static SpacePos origin(Id system) {
        return new SpacePos(system, 0, 0, 0);
    }

    /**
     * {@return cette position déplacée, arrondie au mètre}
     *
     * @param offset le déplacement en mètres
     * @throws ArithmeticException si le résultat sort des bornes d'un {@code long}
     */
    public SpacePos plus(Vec3d offset) {
        return new SpacePos(system, Math.addExact(x, round(offset.x())), Math.addExact(y, round(offset.y())),
                Math.addExact(z, round(offset.z())));
    }

    /**
     * {@return le vecteur qui va de {@code origin} à cette position}
     *
     * @param origin le point de départ du vecteur
     * @throws IllegalArgumentException si les deux positions ne sont pas du même système
     * @throws ArithmeticException      si l'écart sort des bornes d'un {@code long}
     */
    public Vec3d relativeTo(SpacePos origin) {
        if (!system.equals(origin.system)) {
            throw new IllegalArgumentException("positions of different systems: " + system + " and " + origin.system);
        }
        return new Vec3d(Math.subtractExact(x, origin.x), Math.subtractExact(y, origin.y),
                Math.subtractExact(z, origin.z));
    }

    /**
     * {@return la distance en mètres}
     *
     * @param other l'autre position, du même système
     * @throws IllegalArgumentException si les deux positions ne sont pas du même système
     */
    public double distanceTo(SpacePos other) {
        return relativeTo(other).length();
    }

    /**
     * {@return le point du segment vers {@code target}}
     *
     * @param target   l'autre bout, du même système
     * @param fraction de 0 (ici) à 1 (là-bas)
     * @throws IllegalArgumentException si les deux positions ne sont pas du même système
     */
    public SpacePos towards(SpacePos target, double fraction) {
        return fraction >= 1 && system.equals(target.system) ? target : plus(target.relativeTo(this).scale(fraction));
    }

    private static long round(double value) {
        if (!(Math.abs(value) < 9.2e18)) {
            throw new ArithmeticException("offset out of range: " + value);
        }
        return Math.round(value);
    }
}
