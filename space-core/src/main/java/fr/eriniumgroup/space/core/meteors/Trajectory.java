package fr.eriniumgroup.space.core.meteors;

import fr.eriniumgroup.space.core.coordinates.Vec3d;

/**
 * La trajectoire d'un corps qui tombe : la pesanteur, puis la traînée de l'air. Un bloc vaut un mètre.
 *
 * <p>La traînée est résolue de façon implicite ({@code v' = v / (1 + k|v|dt)}) : quelle que soit la densité ou la
 * vitesse, elle freine sans jamais renverser le mouvement. Aucun résultat n'est infini ni indéfini.
 */
public final class Trajectory {
    /** Au-delà, une composante est ramenée à cette valeur : un calcul qui déborde reste un nombre. */
    private static final double CEILING = 1.0e9;

    private Trajectory() {
    }

    /**
     * Où en est le corps après un pas.
     *
     * @param position la position, en blocs
     * @param velocity la vitesse, en mètres par seconde
     */
    public record State(Vec3d position, Vec3d velocity) {
    }

    /**
     * {@return l'état après un pas de {@code seconds}}
     *
     * @param position   la position, en blocs
     * @param velocity   la vitesse, en mètres par seconde
     * @param gravity    la pesanteur vers le bas, en m/s²
     * @param airDensity la densité de l'air, en kg/m³ ; zéro dans le vide
     * @param dragArea   la surface de traînée, coefficient compris, en m²
     * @param mass       la masse, en kg
     * @param seconds    la durée du pas
     */
    public static State step(Vec3d position, Vec3d velocity, double gravity, double airDensity, double dragArea,
            double mass, double seconds) {
        double dt = finite(seconds);
        double x = finite(velocity.x());
        double y = finite(velocity.y() - finite(gravity) * dt);
        double z = finite(velocity.z());
        double air = 0.5 * Math.max(0, finite(airDensity)) * Math.max(0, finite(dragArea));
        double factor = 1;
        if (air > 0) {
            double speed = Math.sqrt(x * x + y * y + z * z);
            // Sans masse, l'air l'arrête net.
            factor = mass > 0 ? 1 / (1 + air / mass * speed * dt) : 0;
        }
        Vec3d next = new Vec3d(finite(x * factor), finite(y * factor), finite(z * factor));
        Vec3d moved = new Vec3d(finite(position.x() + next.x() * dt), finite(position.y() + next.y() * dt),
                finite(position.z() + next.z() * dt));
        return new State(moved, next);
    }

    private static double finite(double value) {
        if (Double.isNaN(value)) {
            return 0;
        }
        return Math.max(-CEILING, Math.min(CEILING, value));
    }
}
