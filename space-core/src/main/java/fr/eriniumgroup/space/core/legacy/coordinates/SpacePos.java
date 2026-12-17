package fr.eriniumgroup.space.core.legacy.coordinates;

import fr.eriniumgroup.space.core.coordinates.Vec3d;

/**
 * Position de référence dans l'univers, en blocs entiers. Indépendante des coordonnées de Minecraft. Un débordement
 * lève une exception : une position qui boucle silencieusement enverrait un objet à l'autre bout de l'univers.
 */
public record SpacePos(long x, long y, long z) {
    public static final SpacePos ORIGIN = new SpacePos(0, 0, 0);

    public SpacePos plus(Vec3d offset) {
        return new SpacePos(Math.addExact(x, round(offset.x())), Math.addExact(y, round(offset.y())),
                Math.addExact(z, round(offset.z())));
    }

    /** Vecteur qui va de {@code origin} à cette position. */
    public Vec3d relativeTo(SpacePos origin) {
        return new Vec3d(Math.subtractExact(x, origin.x), Math.subtractExact(y, origin.y),
                Math.subtractExact(z, origin.z));
    }

    public double distanceTo(SpacePos other) {
        return relativeTo(other).length();
    }

    private static long round(double value) {
        if (!(Math.abs(value) < 9.2e18)) {
            throw new ArithmeticException("offset out of range: " + value);
        }
        return Math.round(value);
    }
}
