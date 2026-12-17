package fr.eriniumgroup.space.core.legacy.view;

import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Ce qu'un observateur voit des astres : dans quelle direction, de quelle taille, éclairé d'où. */
public final class SkyView {

    /**
     * @param direction     vecteur unitaire de l'observateur vers l'astre
     * @param angularRadius demi-angle sous lequel on le voit, en radians
     * @param towardStar    vecteur unitaire de l'astre vers l'étoile ; nul pour l'étoile elle-même
     */
    public record Apparent(Body body, Vec3d direction, double distance, double angularRadius, Vec3d towardStar) {
    }

    private SkyView() {
    }

    /** Du plus lointain au plus proche, l'ordre dans lequel les dessiner. */
    public static List<Apparent> of(Universe universe, SpacePos observer, double time) {
        SpacePos star = universe.bodies().stream().filter(body -> body.type() == BodyType.STAR).findFirst()
                .map(body -> universe.positionOf(body.id(), time)).orElse(SpacePos.ORIGIN);
        List<Apparent> seen = new ArrayList<>();
        for (Body body : universe.bodies()) {
            SpacePos position = universe.positionOf(body.id(), time);
            Vec3d offset = position.relativeTo(observer);
            double distance = offset.length();
            if (distance == 0) {
                continue;
            }
            double angle = Math.asin(Math.min(1, body.radius() / distance));
            seen.add(new Apparent(body, offset.scale(1 / distance), distance, angle,
                    unit(star.relativeTo(position))));
        }
        seen.sort(Comparator.comparingDouble(Apparent::distance).reversed());
        return seen;
    }

    private static Vec3d unit(Vec3d vector) {
        double length = vector.length();
        return length == 0 ? Vec3d.ZERO : vector.scale(1 / length);
    }
}
