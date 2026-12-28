package fr.eriniumgroup.space.example.common;

import fr.eriniumgroup.space.core.coordinates.Vec3d;

/**
 * Comment le ciel d'un astre est tourné au-dessus de qui s'y tient : l'étoile est là où le jeu met son soleil, à l'heure
 * du monde (celle que suit la lumière), et tout le reste tourne avec elle. L'univers a ses orbites dans le plan XZ et Y
 * au nord ; le jeu a y vers le haut et fait passer le soleil par l'est ({@code +x}), le zénith et l'ouest.
 *
 * <p>Le repère est celui d'un observateur à l'équateur : une rotation, jamais un miroir.
 *
 * @param turn l'angle, dans le plan XZ de l'univers, de la verticale de l'observateur
 */
public record SkyFrame(double turn) {

    /**
     * {@return le ciel à cette heure}
     *
     * @param towardStar la direction de l'étoile dans l'univers
     * @param timeOfDay  la part de jour écoulée depuis midi ({@code Level.getTimeOfDay})
     */
    public static SkyFrame of(Vec3d towardStar, double timeOfDay) {
        return new SkyFrame(Math.atan2(towardStar.z(), towardStar.x()) + timeOfDay * 2 * Math.PI);
    }

    /**
     * {@return une direction de l'univers telle qu'on la voit du sol : x vers l'est, y vers le haut, z vers le sud}
     *
     * @param direction la direction dans l'univers
     */
    public Vec3d local(Vec3d direction) {
        double cos = Math.cos(turn);
        double sin = Math.sin(turn);
        return new Vec3d(-direction.x() * sin + direction.z() * cos, direction.x() * cos + direction.z() * sin,
                direction.y());
    }
}
