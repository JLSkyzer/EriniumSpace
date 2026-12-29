package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;

/**
 * La rotation d'un astre sur lui-même, à partir de sa période ({@link Body#rotationPeriod()}, négative pour un astre qui
 * tourne à l'envers) et de son axe ({@link AxialTilt}). Pour qui le dessine, ou calcule ce qui se voit depuis un point de
 * sa surface. Elle se calcule pareil sur le serveur et sur le client.
 */
public final class BodySpin {
    private BodySpin() {
    }

    /**
     * {@return l'axe de rotation de l'astre, de longueur un, dans les axes de son système}
     *
     * @param body l'astre
     */
    public static Vec3d axis(Body body) {
        return lean(AxialTilt.of(body)).rotate(new Vec3d(0, 1, 0));
    }

    /**
     * {@return l'orientation de l'astre à cet instant : d'abord son tour sur lui-même (règle de la main droite autour de
     * son axe ; à l'envers pour une période négative), puis le penchant de l'axe}
     *
     * @param body l'astre
     * @param time l'instant en secondes d'univers
     */
    public static Quat orientation(Body body, double time) {
        double period = body.rotationPeriod();
        // Le reste par la période d'abord : multiplier une grande date ferait perdre la précision. Une période négative
        // donne un angle négatif : l'astre tourne à l'envers.
        double angle = period == 0 ? 0 : 2 * Math.PI * ((time % period) / period);
        return lean(AxialTilt.of(body)).multiply(Quat.axisAngle(new Vec3d(0, 1, 0), angle));
    }

    /** La bascule de l'axe {@code y}, autour de la direction horizontale de l'azimut. */
    private static Quat lean(AxialTilt tilt) {
        return Quat.axisAngle(new Vec3d(Math.cos(tilt.azimuth()), 0, Math.sin(tilt.azimuth())), tilt.tilt());
    }
}
