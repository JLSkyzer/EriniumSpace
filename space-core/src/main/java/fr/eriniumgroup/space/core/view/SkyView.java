package fr.eriniumgroup.space.core.view;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Ce qu'un observateur voit : les astres de son système, et toutes les sources de lumière, de partout. */
public final class SkyView {
    private static final double METRES_PER_LIGHT_YEAR = 9.4607304725808e15;

    private SkyView() {
    }

    /**
     * @param direction     vecteur unitaire de l'observateur vers l'astre, dans les axes du système
     * @param distance      en mètres
     * @param angularRadius demi-angle sous lequel on le voit, en radians
     * @param towardLight   vecteur unitaire de l'astre vers la lumière la plus forte de son système ; nul pour une
     *                      source de lumière, ou sans aucune
     */
    public record Apparent(Body body, Vec3d direction, double distance, double angularRadius, Vec3d towardLight) {
    }

    /**
     * @param bodies les astres du système de l'observateur, du plus lointain au plus proche, l'ordre de dessin
     * @param lights les astres qui éclairent, tous systèmes confondus, du plus fort au plus faible vu d'ici
     */
    public record Sky(List<Apparent> bodies, List<Apparent> lights) {
    }

    private record Placed(Body body, SpacePos at) {
    }

    public static Sky of(Universe universe, Pose observer, double time) {
        SpacePos eye = observer.position();
        List<Placed> placed = new ArrayList<>();
        for (Body body : universe.bodies()) {
            universe.poseOf(Ref.body(body.id()), time)
                    .ifPresent(pose -> placed.add(new Placed(body, pose.position())));
        }
        List<Apparent> bodies = new ArrayList<>();
        List<Apparent> lights = new ArrayList<>();
        for (Placed seen : placed) {
            Body body = seen.body();
            Optional<Vec3d> offset = offset(universe, eye, seen.at());
            if (offset.isEmpty()) {
                continue;
            }
            double distance = offset.get().length();
            if (distance == 0) {
                continue;
            }
            Vec3d toward = body.luminosity() > 0 ? Vec3d.ZERO : brightest(placed, seen.at(), body.system());
            Apparent apparent = new Apparent(body, offset.get().scale(1 / distance), distance,
                    Math.asin(Math.min(1, body.radius() / distance)), toward);
            if (body.system().equals(eye.system())) {
                bodies.add(apparent);
            }
            if (body.luminosity() > 0) {
                lights.add(apparent);
            }
        }
        bodies.sort(Comparator.comparingDouble(Apparent::distance).reversed());
        lights.sort(Comparator.comparingDouble((Apparent a) -> a.body().luminosity() / a.distance() / a.distance())
                .reversed());
        return new Sky(List.copyOf(bodies), List.copyOf(lights));
    }

    private static Vec3d brightest(List<Placed> placed, SpacePos from, Id system) {
        Vec3d best = Vec3d.ZERO;
        double strength = 0;
        for (Placed light : placed) {
            if (light.body().luminosity() <= 0 || !light.body().system().equals(system)) {
                continue;
            }
            Vec3d offset = light.at().relativeTo(from);
            double distance = offset.length();
            if (distance > 0 && light.body().luminosity() / distance / distance > strength) {
                strength = light.body().luminosity() / distance / distance;
                best = offset.scale(1 / distance);
            }
        }
        return best;
    }

    /** En mètres ; entre deux systèmes, par leurs places dans la galaxie. Vide pour un système inconnu. */
    private static Optional<Vec3d> offset(Universe universe, SpacePos from, SpacePos to) {
        if (from.system().equals(to.system())) {
            return Optional.of(to.relativeTo(from));
        }
        Optional<StarSystem> here = universe.system(from.system());
        Optional<StarSystem> there = universe.system(to.system());
        if (here.isEmpty() || there.isEmpty()) {
            return Optional.empty();
        }
        GalacticPos p = here.get().position();
        GalacticPos q = there.get().position();
        Vec3d between = new Vec3d(q.x() - p.x(), q.y() - p.y(), q.z() - p.z()).scale(METRES_PER_LIGHT_YEAR);
        return Optional.of(between.plus(to.relativeTo(SpacePos.origin(to.system()))
                .minus(from.relativeTo(SpacePos.origin(from.system())))));
    }
}
