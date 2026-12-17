package fr.eriniumgroup.space.example.client;

import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Ce qu'un observateur voit des astres de son système : dans quelle direction, de quelle taille, éclairé d'où. */
final class SkyView {

    /**
     * @param direction     vecteur unitaire de l'observateur vers l'astre
     * @param angularRadius demi-angle sous lequel on le voit, en radians
     * @param towardStar    vecteur unitaire de l'astre vers l'étoile ; nul pour l'étoile elle-même
     */
    record Apparent(Body body, Vec3d direction, double distance, double angularRadius, Vec3d towardStar) {
    }

    private SkyView() {
    }

    /** Du plus lointain au plus proche, l'ordre dans lequel les dessiner. */
    static List<Apparent> of(Universe universe, SpacePos observer, double time) {
        SpacePos star = star(universe, observer, time);
        List<Apparent> seen = new ArrayList<>();
        for (Body body : universe.bodies()) {
            SpacePos position = position(universe, body, time);
            if (position == null || !position.system().equals(observer.system())) {
                continue;
            }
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

    static SpacePos position(Universe universe, Body body, double time) {
        return universe.poseOf(Ref.body(body.id()), time).map(pose -> pose.position()).orElse(null);
    }

    /** La première étoile du système de l'observateur, à défaut l'origine de ce système. */
    static SpacePos star(Universe universe, SpacePos observer, double time) {
        for (Body body : universe.bodies()) {
            if (body.type().equals(Body.STAR) && body.system().equals(observer.system())) {
                SpacePos at = position(universe, body, time);
                if (at != null) {
                    return at;
                }
            }
        }
        return SpacePos.origin(observer.system());
    }

    static Vec3d unit(Vec3d vector) {
        double length = vector.length();
        return length == 0 ? Vec3d.ZERO : vector.scale(1 / length);
    }
}
