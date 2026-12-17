package fr.eriniumgroup.space.core.coordinates;

import java.util.Objects;

/**
 * Position, orientation et mouvement à un instant, dans le repère du système.
 *
 * <p><strong>Conventions, écrites telles quelles dans les sauvegardes.</strong> Le repère d'une chose a son avant en
 * {@code -Z}, sa droite en {@code +X} et son haut en {@code +Y}, comme les modèles d'AxionEngine. L'orientation tourne
 * ce repère vers celui qui le contient : {@code orientation.rotate(new Vec3d(0, 0, -1))} est son avant ; sans
 * rotation, la chose regarde vers le nord. La vitesse et la vitesse angulaire sont exprimées dans le repère du système,
 * pas dans celui de la chose.
 *
 * @param position        où
 * @param orientation     du repère de la chose vers celui du système
 * @param velocity        vitesse en mètres par seconde d'univers
 * @param angularVelocity axe de rotation, dans le repère du système, multiplié par les radians par seconde d'univers
 */
public record Pose(SpacePos position, Quat orientation, Vec3d velocity, Vec3d angularVelocity) {

    /**
     * Refuse les valeurs nulles.
     *
     * @param position        où
     * @param orientation     du repère de la chose vers celui du système
     * @param velocity        vitesse en mètres par seconde d'univers
     * @param angularVelocity axe de rotation, dans le repère du système, multiplié par les radians par seconde d'univers
     */
    public Pose {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(orientation, "orientation");
        Objects.requireNonNull(velocity, "velocity");
        Objects.requireNonNull(angularVelocity, "angularVelocity");
    }

    /**
     * {@return une pose immobile et non tournée à cet endroit}
     *
     * @param position l'endroit
     */
    public static Pose at(SpacePos position) {
        return new Pose(position, Quat.IDENTITY, Vec3d.ZERO, Vec3d.ZERO);
    }

    /**
     * {@return la pose intermédiaire : position et vitesses en ligne droite, orientation par le plus court chemin}
     *
     * @param target   la pose visée, du même système
     * @param fraction de 0 (celle-ci) à 1 (la visée)
     * @throws IllegalArgumentException si les deux poses ne sont pas du même système
     */
    public Pose towards(Pose target, double fraction) {
        return new Pose(position.towards(target.position, fraction), orientation.slerp(target.orientation, fraction),
                velocity.plus(target.velocity.minus(velocity).scale(fraction)),
                angularVelocity.plus(target.angularVelocity.minus(angularVelocity).scale(fraction)));
    }
}
