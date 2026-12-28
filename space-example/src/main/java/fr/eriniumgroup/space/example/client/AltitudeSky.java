package fr.eriniumgroup.space.example.client;

import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.LocalAltitude;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.example.common.Looks;
import java.util.Optional;
import net.minecraft.client.Minecraft;

/**
 * Le ciel qui suit l'altitude : à la surface d'un astre à loi d'altitude, le ciel s'assombrit, les étoiles sortent, puis
 * l'horizon se courbe et l'astre apparaît sous les pieds, cerné de son air. Les seuils sont ceux de l'exemple.
 */
final class AltitudeSky {
    /** En mètres : le ciel commence à s'assombrir, puis est noir. */
    private static final double DARKENS_FROM = 1000;
    private static final double BLACK_FROM = 6000;
    /** En mètres : l'astre commence à se dessiner sous l'horizon, puis y est entier. */
    private static final double CURVES_FROM = 1500;
    private static final double CURVED_FROM = 5000;

    /**
     * @param body     l'astre sous les pieds
     * @param darkness de 0 (le ciel du jeu) à 1 (noir)
     * @param curve    de 0 (horizon plat) à 1 (l'astre dessiné)
     * @param dip      l'angle de l'horizon sous l'horizontale, en radians
     */
    record View(Body body, float darkness, float curve, double dip) {
    }

    private AltitudeSky() {
    }

    /** {@return ce que la caméra voit à cette hauteur ; vide près du sol, ou hors d'un astre à altitude} */
    static Optional<View> at(double cameraY) {
        ClientSpace space = SpaceClientApi.get().orElse(null);
        if (space == null || Minecraft.getInstance().level == null) {
            return Optional.empty();
        }
        LocalAltitude here = space.localAltitude().orElse(null);
        Body body = here == null ? null : space.universe().body(here.body()).orElse(null);
        if (body == null) {
            return Optional.empty();
        }
        double altitude = here.metres(cameraY);
        float darkness = smooth(altitude, DARKENS_FROM, BLACK_FROM);
        float curve = smooth(altitude, CURVES_FROM, CURVED_FROM);
        if (darkness <= 0 && curve <= 0) {
            return Optional.empty();
        }
        double radius = body.radius();
        double dip = altitude > 0 && radius > 0 ? Math.acos(radius / (radius + altitude)) : 0;
        return Optional.of(new View(body, darkness, curve, dip));
    }

    /** La couleur de l'astre vu d'en haut, pour la brume : celle de ses couleurs, un peu voilée. */
    static float[] ground(Body body) {
        int color = Looks.colors(body).main();
        return new float[] {(color >> 16 & 0xff) / 255f * 0.8f, (color >> 8 & 0xff) / 255f * 0.8f,
            (color & 0xff) / 255f * 0.8f};
    }

    private static float smooth(double value, double from, double to) {
        double t = Math.max(0, Math.min(1, (value - from) / (to - from)));
        return (float) (t * t * (3 - 2 * t));
    }
}
