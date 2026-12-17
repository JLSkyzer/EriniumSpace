package fr.eriniumgroup.space.core.world_generation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.asteroids.AsteroidField;
import fr.eriniumgroup.space.core.legacy.bodies.Atmosphere;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.legacy.bodies.Surface;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.zones.Zone;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiFunction;

/** Lit les définitions JSON du moddeur. Un fichier invalide est écarté et signalé, jamais fatal. */
public final class DefinitionLoader {
    private static final int FORMAT = 1;

    private DefinitionLoader() {
    }

    public static Universe.Built loadBodies(Map<Id, String> jsonById) {
        List<Body> bodies = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        new TreeMap<>(jsonById).forEach((id, json) -> {
            try {
                bodies.add(body(id, new Fields(parse(json), "")));
            } catch (IllegalArgumentException e) {
                problems.add(id + ": " + e.getMessage());
            }
        });
        Universe.Built built = Universe.of(bodies);
        problems.addAll(built.problems());
        return new Universe.Built(built.universe(), problems);
    }

    /** Ce qu'on a pu lire, et pourquoi le reste a été écarté. */
    public record Loaded<T>(List<T> items, List<String> problems) {
    }

    public static Loaded<AsteroidField> loadFields(Map<Id, String> jsonById) {
        return load(jsonById, DefinitionLoader::field);
    }

    public static Loaded<Zone> loadZones(Map<Id, String> jsonById) {
        return load(jsonById, (id, fields) -> new Zone(id, fields.text("name"), fields.id("around"),
                fields.positive("radius"), fields.text("warning")));
    }

    private static <T> Loaded<T> load(Map<Id, String> jsonById, BiFunction<Id, Fields, T> reader) {
        List<T> items = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        new TreeMap<>(jsonById).forEach((id, json) -> {
            try {
                Fields fields = new Fields(parse(json), "");
                if (fields.number("format") != FORMAT) {
                    throw new IllegalArgumentException("unsupported 'format', expected " + FORMAT);
                }
                items.add(reader.apply(id, fields));
            } catch (IllegalArgumentException e) {
                problems.add(id + ": " + e.getMessage());
            }
        });
        return new Loaded<>(List.copyOf(items), List.copyOf(problems));
    }

    private static AsteroidField field(Id id, Fields fields) {
        List<AsteroidField.Ore> ores = new ArrayList<>();
        for (Fields ore : fields.list("ores")) {
            ores.add(new AsteroidField.Ore(ore.id("block"), ore.atLeastZero("chance")));
        }
        // La carte et le ciel calculent la position de chacun : le nombre doit rester raisonnable.
        if (fields.whole("count") > 5000) {
            throw new IllegalArgumentException("field 'count' must be at most 5000");
        }
        return new AsteroidField(id, fields.text("name"), fields.id("around"), fields.positive("radius"),
                fields.atLeastZero("width"), fields.atLeastZero("height"), fields.positive("period"),
                fields.whole("count"), fields.whole("min_size"), fields.whole("max_size"), fields.id("rock"), ores);
    }

    private static JsonObject parse(String json) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (root.isJsonObject()) {
                return root.getAsJsonObject();
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("unreadable JSON: " + e.getMessage(), e);
        }
        throw new IllegalArgumentException("the JSON root must be an object");
    }

    private static Body body(Id id, Fields fields) {
        if (fields.number("format") != FORMAT) {
            throw new IllegalArgumentException("unsupported 'format', expected " + FORMAT);
        }
        Id parent = fields.has("parent") ? fields.id("parent") : null;
        if (parent == null && fields.has("orbit")) {
            // Sans quoi un « parent » mal orthographié ferait de cet astre un candidat à la racine.
            throw new IllegalArgumentException("field 'orbit' needs a 'parent'");
        }
        OrbitElements orbit = parent == null ? null : orbit(fields.object("orbit"));
        Atmosphere atmosphere = null;
        if (fields.has("atmosphere")) {
            Fields a = fields.object("atmosphere");
            atmosphere = new Atmosphere(a.atLeastZero("height"), a.color("color"));
        }
        Surface surface = null;
        if (fields.has("surface")) {
            Fields s = fields.object("surface");
            int[] landing = s.point("landing");
            surface = new Surface(s.id("dimension"), landing[0], landing[1], landing[2]);
        }
        int color = fields.color("color");
        int secondaryColor = fields.has("secondary_color") ? fields.color("secondary_color") : color;
        return new Body(id, fields.text("name"), fields.type("type"), parent, orbit, fields.positive("radius"),
                fields.atLeastZero("surface_gravity"), fields.positive("sphere_of_influence"),
                fields.positive("rotation_period"), atmosphere, surface, color, secondaryColor);
    }

    private static OrbitElements orbit(Fields o) {
        return new OrbitElements(o.number("semi_major_axis"), o.number("eccentricity"),
                Math.toRadians(o.number("inclination")), Math.toRadians(o.number("ascending_node")),
                Math.toRadians(o.number("argument_of_periapsis")), Math.toRadians(o.number("mean_anomaly_at_epoch")),
                o.number("period"));
    }

    /** Accès aux champs d'un objet JSON, avec le nom complet du champ dans chaque erreur. */
    private record Fields(JsonObject json, String prefix) {
        boolean has(String name) {
            return json.has(name) && !json.get(name).isJsonNull();
        }

        private JsonElement get(String name) {
            if (!has(name)) {
                throw error(name, "is missing");
            }
            return json.get(name);
        }

        private IllegalArgumentException error(String name, String what) {
            return new IllegalArgumentException("field '" + prefix + name + "' " + what);
        }

        String text(String name) {
            JsonElement element = get(name);
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
                throw error(name, "must be a string");
            }
            return element.getAsString();
        }

        Id id(String name) {
            try {
                return Id.parse(text(name));
            } catch (IllegalArgumentException e) {
                throw error(name, "is not a valid id: " + e.getMessage());
            }
        }

        double number(String name) {
            JsonElement element = get(name);
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()
                    || !Double.isFinite(element.getAsDouble())) {
                throw error(name, "must be a finite number");
            }
            return element.getAsDouble();
        }

        double positive(String name) {
            double value = number(name);
            if (value <= 0) {
                throw error(name, "must be positive");
            }
            return value;
        }

        double atLeastZero(String name) {
            double value = number(name);
            if (value < 0) {
                throw error(name, "must not be negative");
            }
            return value;
        }

        Fields object(String name) {
            JsonElement element = get(name);
            if (!element.isJsonObject()) {
                throw error(name, "must be an object");
            }
            return new Fields(element.getAsJsonObject(), prefix + name + ".");
        }

        int whole(String name) {
            double value = number(name);
            if (value != Math.rint(value) || Math.abs(value) > Integer.MAX_VALUE) {
                throw error(name, "must be a whole number");
            }
            return (int) value;
        }

        /** Une liste d'objets ; absente, elle est vide. */
        List<Fields> list(String name) {
            if (!has(name)) {
                return List.of();
            }
            JsonElement element = get(name);
            if (!element.isJsonArray()) {
                throw error(name, "must be a list");
            }
            List<Fields> items = new ArrayList<>();
            for (JsonElement item : element.getAsJsonArray()) {
                if (!item.isJsonObject()) {
                    throw error(name, "must hold objects");
                }
                items.add(new Fields(item.getAsJsonObject(), prefix + name + "."));
            }
            return items;
        }

        int color(String name) {
            String value = text(name);
            if (!value.matches("#[0-9a-fA-F]{6}")) {
                throw error(name, "must look like #rrggbb");
            }
            return Integer.parseInt(value.substring(1), 16);
        }

        BodyType type(String name) {
            try {
                return BodyType.valueOf(text(name).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw error(name, "must be star, planet or moon");
            }
        }

        int[] point(String name) {
            JsonElement element = get(name);
            if (!element.isJsonArray() || element.getAsJsonArray().size() != 3) {
                throw error(name, "must be [x, y, z]");
            }
            JsonArray array = element.getAsJsonArray();
            int[] point = new int[3];
            for (int i = 0; i < 3; i++) {
                JsonElement value = array.get(i);
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                    throw error(name, "must hold three whole numbers");
                }
                double number = value.getAsDouble();
                if (number != Math.rint(number) || Math.abs(number) > 30_000_000) {
                    throw error(name, "must hold three whole numbers inside the world limit");
                }
                point[i] = (int) number;
            }
            return point;
        }
    }
}
