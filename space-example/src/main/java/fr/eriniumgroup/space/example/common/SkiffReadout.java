package fr.eriniumgroup.space.example.common;

import fr.eriniumgroup.space.api.client.LocalAltitude;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * The distance line of the skiff's display. On the surface of a body it is the altitude: in a surface world the point
 * of view is that of the body itself, so a distance between positions would read zero all the way up. Elsewhere it is
 * the distance to the surface of the body.
 */
public final class SkiffReadout {
    private SkiffReadout() {
    }

    /**
     * @param universe the bodies
     * @param places   where a body is now, empty when unknown
     * @param from     the point of view, empty when unknown
     * @param altitude how the heights of the player's world become altitudes, empty away from a surface
     * @param target   the body the autopilot aims at, empty for the nearest one
     * @param y        the player's height in their world
     */
    public static Optional<String> line(Universe universe, Function<Id, Optional<SpacePos>> places,
            Optional<SpacePos> from, Optional<LocalAltitude> altitude, Optional<Id> target, double y) {
        if (from.isEmpty()) {
            return Optional.empty();
        }
        Optional<Body> found = target.isPresent() ? universe.body(target.get())
                : altitude.isPresent() ? universe.body(altitude.get().body())
                        : universe.bodies().stream().min(Comparator.comparingDouble(
                                body -> above(places, body, from.get())));
        return found.map(body -> {
            double metres = altitude.filter(here -> here.body().equals(body.id())).map(here -> here.metres(y))
                    .orElseGet(() -> above(places, body, from.get()));
            return body.name().fallback() + ": " + format(metres);
        });
    }

    /** How far the point is from the surface of the body, negative inside it. */
    private static double above(Function<Id, Optional<SpacePos>> places, Body body, SpacePos from) {
        return places.apply(body.id()).map(at -> at.distanceTo(from) - body.radius()).orElse(Double.POSITIVE_INFINITY);
    }

    private static String format(double metres) {
        if (Double.isInfinite(metres)) {
            return "-";
        }
        double shown = Math.max(0, metres);
        return shown < 10_000 ? Math.round(shown) + " m" : String.format(Locale.ROOT, "%.1f km", shown / 1000);
    }
}
