package fr.eriniumgroup.space.core.coordinates;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/**
 * Position dans un système : des mètres entiers et, pour chaque axe, une fraction de mètre dans {@code [0, 1[}. La
 * coordonnée exacte est {@code x + dx}. Les entiers portent loin sans perdre de précision ; les fractions gardent les
 * petits déplacements, qui s'accumulent. Un débordement lève une exception : une position qui boucle en silence
 * enverrait un objet à l'autre bout de l'univers.
 *
 * <p>Deux positions de systèmes différents ne se comparent pas en mètres : leur écart se mesure en années-lumière, par
 * l'univers.
 *
 * @param system le système stellaire
 * @param x      mètres entiers vers l'est depuis l'origine du système
 * @param y      mètres entiers vers le haut
 * @param z      mètres entiers vers le sud
 * @param dx     fraction de mètre ajoutée à {@code x}, de 0 compris à 1 exclu
 * @param dy     fraction de mètre ajoutée à {@code y}
 * @param dz     fraction de mètre ajoutée à {@code z}
 */
public record SpacePos(Id system, long x, long y, long z, double dx, double dy, double dz) {

    /**
     * Refuse un système nul et une fraction hors de {@code [0, 1[}.
     *
     * @param system le système stellaire
     * @param x      mètres entiers vers l'est depuis l'origine du système
     * @param y      mètres entiers vers le haut
     * @param z      mètres entiers vers le sud
     * @param dx     fraction de mètre ajoutée à {@code x}, de 0 compris à 1 exclu
     * @param dy     fraction de mètre ajoutée à {@code y}
     * @param dz     fraction de mètre ajoutée à {@code z}
     * @throws IllegalArgumentException si une fraction en sort
     */
    public SpacePos {
        Objects.requireNonNull(system, "system");
        dx = fraction(dx);
        dy = fraction(dy);
        dz = fraction(dz);
    }

    /**
     * Une position au mètre juste.
     *
     * @param system le système stellaire
     * @param x      mètres vers l'est depuis l'origine du système
     * @param y      mètres vers le haut
     * @param z      mètres vers le sud
     */
    public SpacePos(Id system, long x, long y, long z) {
        this(system, x, y, z, 0, 0, 0);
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
     * {@return cette position déplacée, fractions de mètre comprises}
     *
     * @param offset le déplacement en mètres
     * @throws ArithmeticException si le résultat sort des bornes d'un {@code long}, ou si le déplacement n'est pas fini
     */
    public SpacePos plus(Vec3d offset) {
        Axis east = Axis.add(x, dx, offset.x());
        Axis up = Axis.add(y, dy, offset.y());
        Axis south = Axis.add(z, dz, offset.z());
        return new SpacePos(system, east.metres, up.metres, south.metres, east.fraction, up.fraction, south.fraction);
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
        return new Vec3d(Math.subtractExact(x, origin.x) + (dx - origin.dx),
                Math.subtractExact(y, origin.y) + (dy - origin.dy),
                Math.subtractExact(z, origin.z) + (dz - origin.dz));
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

    private static double fraction(double value) {
        if (!(value >= 0 && value < 1)) {
            throw new IllegalArgumentException("a fraction of a metre must be in [0, 1): " + value);
        }
        return value + 0.0; // -0.0 et 0.0 doivent être la même position
    }

    private record Axis(long metres, double fraction) {
        static Axis add(long metres, double fraction, double offset) {
            if (!(Math.abs(offset) < 9.2e18)) {
                throw new ArithmeticException("offset out of range: " + offset);
            }
            // La partie entière du déplacement d'abord : l'ajouter à la fraction d'un bloc perdrait celle-ci.
            double whole = Math.floor(offset);
            double rest = fraction + (offset - whole);
            if (rest >= 1) {
                whole += 1;
                rest -= 1;
            }
            return new Axis(Math.addExact(metres, (long) whole), rest);
        }
    }
}
