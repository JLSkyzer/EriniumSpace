package fr.eriniumgroup.space.core.legacy.bodies;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Traduit le nouvel univers pour le code du prototype (navettes, stations, ciel), tant que ce code existe. Il ne
 * connaît qu'un système, un arbre à une racine, des orbites fermées, une surface par astre et une dimension par astre :
 * le reste est écarté et dit. L'apparence vient des composants {@code eriniumspace:colors}
 * ({@code color}, {@code secondary_color}) et {@code eriniumspace:atmosphere} ({@code height}, {@code color}).
 */
public final class LegacyBodies {
    public static final Id COLORS = new Id("eriniumspace", "colors");
    public static final Id ATMOSPHERE = new Id("eriniumspace", "atmosphere");

    private LegacyBodies() {
    }

    public static Universe.Built from(fr.eriniumgroup.space.core.bodies.Universe universe) {
        List<Body> bodies = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (fr.eriniumgroup.space.core.bodies.Body body : universe.bodies()) {
            if (!body.system().equals(StarSystem.DEFAULT)) {
                continue;
            }
            try {
                bodies.add(body(body));
            } catch (RuntimeException e) {
                problems.add(body.id() + ": not usable by the prototype content: " + e.getMessage());
            }
        }
        Universe.Built built = Universe.of(bodies);
        problems.addAll(built.problems());
        return new Universe.Built(built.universe(), problems);
    }

    /** Une place du nouveau modèle que le prototype sait suivre : une orbite fermée autour d'un astre. */
    public static Optional<Anchor> anchor(fr.eriniumgroup.space.core.motion.Anchor anchor) {
        if (!anchor.around().kind().equals(Ref.BODY) || !anchor.motion().type().equals(Motion.KEPLER)) {
            return Optional.empty();
        }
        try {
            return Optional.of(new Anchor(Id.parse(anchor.around().key()), orbit(anchor.motion())));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static Body body(fr.eriniumgroup.space.core.bodies.Body body) {
        Id parent = body.parent().orElse(null);
        OrbitElements orbit = null;
        if (parent != null) {
            orbit = orbit(body.motion());
        } else if (!body.motion().equals(Motion.still())) {
            throw new IllegalArgumentException("a body without parent cannot move");
        }
        BodyType type = body.type().equals(fr.eriniumgroup.space.core.bodies.Body.STAR) ? BodyType.STAR
                : body.type().equals(fr.eriniumgroup.space.core.bodies.Body.MOON) ? BodyType.MOON : BodyType.PLANET;
        int color = 0x808080;
        int secondary = color;
        Optional<String> colors = body.component(COLORS);
        if (colors.isPresent()) {
            JsonObject json = object(colors.get());
            color = color(json, "color");
            secondary = json.has("secondary_color") ? color(json, "secondary_color") : color;
        }
        Atmosphere atmosphere = body.component(ATMOSPHERE)
                .map(text -> new Atmosphere(object(text).get("height").getAsDouble(), color(object(text), "color")))
                .orElse(null);
        Surface surface = body.surfaces().stream().findFirst()
                .map(s -> new Surface(s.dimension(), s.arrivalX(), s.entryY(), s.arrivalZ())).orElse(null);
        return new Body(body.id(), body.name().fallback(), type, parent, orbit, body.radius(), body.gravity(),
                body.sphereOfInfluence(), body.rotationPeriod(), atmosphere, surface, color, secondary);
    }

    private static OrbitElements orbit(Motion motion) {
        if (!motion.type().equals(Motion.KEPLER)) {
            throw new IllegalArgumentException("only closed orbits, not " + motion.type());
        }
        JsonObject o = object(motion.params());
        return new OrbitElements(number(o, "semi_major_axis"), number(o, "eccentricity"), number(o, "inclination"),
                number(o, "ascending_node"), number(o, "argument_of_periapsis"), number(o, "mean_anomaly_at_epoch"),
                number(o, "period"));
    }

    private static JsonObject object(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static double number(JsonObject json, String name) {
        return json.has(name) ? json.get(name).getAsDouble() : 0;
    }

    private static int color(JsonObject json, String name) {
        String value = json.get(name).getAsString();
        if (!value.matches("#[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException(name + " must look like #rrggbb");
        }
        return Integer.parseInt(value.substring(1), 16);
    }
}
