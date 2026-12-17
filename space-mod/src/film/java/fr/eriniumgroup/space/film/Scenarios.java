package fr.eriniumgroup.space.film;

import fr.eriniumgroup.space.client.ClientUniverse;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Anchor;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.view.SkyView;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.world.phys.Vec3;

/** Les scénarios, par nom (propriété {@code eriniumspace.film}). */
final class Scenarios {
    private Scenarios() {
    }

    static List<Shot> named(String name) {
        return switch (name) {
            case "sky" -> sky();
            default -> throw new IllegalArgumentException("unknown film scenario " + name);
        };
    }

    /** La direction d'un astre vu du lieu courant, un peu au-dessus de l'horizon du pont si possible. */
    static Supplier<Vec3> toward(String body) {
        Id id = Id.parse("eriniumspace:" + body);
        return () -> {
            Anchor anchor = ClientUniverse.viewpoint();
            double time = ClientUniverse.time();
            for (SkyView.Apparent seen : SkyView.of(ClientUniverse.universe(),
                    anchor.position(ClientUniverse.universe(), time), time)) {
                if (seen.body().id().equals(id)) {
                    Vec3d d = seen.direction();
                    return new Vec3(d.x(), d.y(), d.z());
                }
            }
            throw new IllegalStateException("not visible: " + id);
        };
    }

    private static List<Shot> sky() {
        return List.of(
                new Shot("space goto eriniumspace:home", 3, 6, toward("home"),
                        "En orbite autour de Terra (2 km de haut pour 10 de rayon)"),
                new Shot(null, 0, 5, toward("sun"), "Helios, l'etoile : sa direction eclaire tous les astres"),
                new Shot(null, 0, 5, toward("moon"), "Luna, a 120 km"),
                new Shot("space time rate 40", 0.5, 12, toward("home"),
                        "Temps accelere x40 : l'orbite tourne, le jour et la nuit defilent"),
                new Shot("space goto eriniumspace:moon", 2, 6, toward("moon"), "En orbite autour de Luna"),
                new Shot(null, 0, 6, toward("home"), "Terra vue depuis Luna"),
                new Shot("space goto eriniumspace:cinder", 2, 6, toward("cinder"), "Cinder et son atmosphere"),
                new Shot("space time rate 1", 0.5, 2, toward("cinder"), "Cinder et son atmosphere"));
    }
}
