package fr.eriniumgroup.space.core.world_generation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.dimensions.Seeds;
import fr.eriniumgroup.space.core.events.EventOverride;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.universe.Motions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Lit et écrit les définitions JSON : data packs, et ce que le moteur sauvegarde des astres changés en jeu. Un fichier
 * invalide est écarté et signalé, jamais fatal. Les liens entre astres sont vérifiés par l'univers, pas ici.
 */
public final class DefinitionLoader {
    private static final int FORMAT = 1;
    private static final Set<String> BODY_FIELDS = Set.of("format", "name", "type", "parent", "system", "motion",
            "radius", "gravity", "sphere_of_influence", "rotation_period", "luminosity", "surfaces", "components",
            "component_versions");
    private static final Set<String> SYSTEM_FIELDS =
            Set.of("format", "name", "position", "components", "component_versions");

    private final Motions motions;
    private final Function<Id, Optional<ComponentRule>> components;

    /**
     * Ce qu'on sait d'un composant déclaré par un mod : sa version, la conversion des versions anciennes, et une
     * vérification qui lève {@link IllegalArgumentException} si le JSON ne se lit pas.
     */
    public record ComponentRule(int version, BiFunction<String, Integer, String> upgrade, Consumer<String> check) {
    }

    public DefinitionLoader(Motions motions) {
        this(motions, id -> Optional.empty());
    }

    public DefinitionLoader(Motions motions, Function<Id, Optional<ComponentRule>> components) {
        this.motions = Objects.requireNonNull(motions, "motions");
        this.components = Objects.requireNonNull(components, "components");
    }

    public Loaded<Body> loadBodies(Map<Id, String> jsonById) {
        Map<Id, Map<Id, Integer>> kept = new HashMap<>();
        Loaded<Body> loaded = load(jsonById, (id, fields) -> body(id, fields, kept));
        return new Loaded<>(loaded.items(), loaded.problems(), Map.copyOf(kept));
    }

    public Loaded<StarSystem> loadSystems(Map<Id, String> jsonById) {
        Map<Id, Map<Id, Integer>> kept = new HashMap<>();
        Loaded<StarSystem> loaded = load(jsonById, (id, fields) -> system(id, fields, kept));
        return new Loaded<>(loaded.items(), loaded.problems(), Map.copyOf(kept));
    }

    /**
     * L'astre tel qu'un data pack l'écrirait, les lois de mouvement et les composants à leur version.
     *
     * @param keptVersions les versions des composants gardés tels quels, pour ne pas les réécrire sous une autre
     */
    public String write(Body body, Map<Id, Integer> keptVersions) {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        root.add("name", label(body.name()));
        root.addProperty("type", body.type().toString());
        body.parent().ifPresent(parent -> root.addProperty("parent", parent.toString()));
        root.addProperty("system", body.system().toString());
        root.add("motion", motion(body.motion()));
        root.addProperty("radius", body.radius());
        root.addProperty("gravity", body.gravity());
        root.addProperty("sphere_of_influence", body.sphereOfInfluence());
        root.addProperty("rotation_period", body.rotationPeriod());
        root.addProperty("luminosity", body.luminosity());
        JsonArray surfaces = new JsonArray();
        for (Surface surface : body.surfaces()) {
            JsonObject object = new JsonObject();
            object.addProperty("id", surface.id().toString());
            object.addProperty("dimension", surface.dimension().toString());
            Box box = surface.box();
            object.add("box", numbers(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()));
            object.add("arrival", numbers(surface.arrivalX(), surface.arrivalZ()));
            object.addProperty("entry_y", surface.entryY());
            object.addProperty("exit_y", surface.exitY());
            surface.template().ifPresent(template -> object.addProperty("template", template.toString()));
            surface.seed().ifPresent(seed -> object.addProperty("seed", seed));
            surface.clock().ifPresent(clock -> object.add("clock", law(clock)));
            surface.weather().ifPresent(weather -> object.add("weather", law(weather)));
            surface.provider().ifPresent(provider -> object.addProperty("provider", provider.toString()));
            if (surface.keepLoaded()) {
                object.addProperty("keep_loaded", true);
            }
            surfaces.add(object);
        }
        root.add("surfaces", surfaces);
        writeComponents(root, body.componentKeys(), body::component, keptVersions);
        return root.toString();
    }

    public String write(StarSystem system, Map<Id, Integer> keptVersions) {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        root.add("name", label(system.name()));
        JsonArray position = new JsonArray();
        position.add(system.position().x());
        position.add(system.position().y());
        position.add(system.position().z());
        root.add("position", position);
        writeComponents(root, system.componentKeys(), system::component, keptVersions);
        return root.toString();
    }

    /**
     * Ce qu'on a pu lire, et pourquoi le reste a été écarté.
     *
     * @param componentVersions par identifiant d'astre ou de système, la version des composants gardés tels quels
     */
    public record Loaded<T>(List<T> items, List<Notice> problems, Map<Id, Map<Id, Integer>> componentVersions) {
        public Loaded(List<T> items, List<Notice> problems) {
            this(items, problems, Map.of());
        }
    }

    private static final Set<String> EVENT_FIELDS = Set.of("format", "type", "enabled", "interval", "duration",
            "catch_up");

    /** Les réglages des types d'événements ; deux fichiers pour un même type : le premier par identifiant sert. */
    public static Loaded<EventOverride> loadEvents(Map<Id, String> jsonById) {
        Set<Id> seen = new HashSet<>();
        return load(jsonById, (id, fields) -> {
            fields.only(EVENT_FIELDS);
            Id type = fields.id("type");
            EventOverride override = new EventOverride(type, !fields.has("enabled") || fields.bool("enabled"),
                    fields.has("interval") ? OptionalDouble.of(fields.atLeastZero("interval")) : OptionalDouble.empty(),
                    fields.has("duration") ? OptionalDouble.of(fields.atLeastZero("duration")) : OptionalDouble.empty(),
                    catchUp(fields));
            if (!seen.add(type)) {
                throw new IllegalArgumentException("another file already sets the event type " + type);
            }
            return override;
        });
    }

    private static OptionalInt catchUp(Fields fields) {
        if (!fields.has("catch_up")) {
            return OptionalInt.empty();
        }
        int count = fields.whole("catch_up");
        if (count < 1 || count > EventOverride.MOST_CAUGHT_UP) {
            throw new IllegalArgumentException("field 'catch_up' must be from 1 to " + EventOverride.MOST_CAUGHT_UP);
        }
        return OptionalInt.of(count);
    }

    private static <T> Loaded<T> load(Map<Id, String> jsonById, BiFunction<Id, Fields, T> reader) {
        List<T> items = new ArrayList<>();
        List<Notice> problems = new ArrayList<>();
        new TreeMap<>(jsonById).forEach((id, json) -> {
            try {
                Fields fields = new Fields(parse(json), "");
                if (fields.number("format") != FORMAT) {
                    throw new IllegalArgumentException("unsupported 'format', expected " + FORMAT);
                }
                items.add(reader.apply(id, fields));
            } catch (IllegalArgumentException e) {
                problems.add(Notice.of("data.definition", "%1$s: %2$s", id, e.getMessage()));
            }
        });
        return new Loaded<>(List.copyOf(items), List.copyOf(problems));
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

    private Body body(Id id, Fields fields, Map<Id, Map<Id, Integer>> kept) {
        fields.only(BODY_FIELDS);
        Body.Builder builder = Body.builder(id).radius(fields.positive("radius"));
        if (fields.has("name")) {
            builder.name(fields.label("name"));
        }
        if (fields.has("type")) {
            builder.type(fields.id("type"));
        }
        if (fields.has("parent")) {
            builder.parent(fields.id("parent"));
        }
        if (fields.has("system")) {
            builder.system(fields.id("system"));
        }
        if (fields.has("motion")) {
            builder.motion(motion(fields.object("motion")));
        }
        if (fields.has("gravity")) {
            builder.gravity(fields.number("gravity"));
        }
        if (fields.has("sphere_of_influence")) {
            builder.sphereOfInfluence(fields.atLeastZero("sphere_of_influence"));
        }
        if (fields.has("rotation_period")) {
            builder.rotationPeriod(fields.number("rotation_period"));
        }
        if (fields.has("luminosity")) {
            builder.luminosity(fields.atLeastZero("luminosity"));
        }
        Set<Id> surfaces = new java.util.HashSet<>();
        for (Fields surface : fields.list("surfaces")) {
            Surface read = surface(surface);
            if (!surfaces.add(read.id())) {
                throw new IllegalArgumentException("field 'surfaces' declares " + read.id() + " twice");
            }
            builder.surface(read);
        }
        readComponents(id, fields, kept, builder::component);
        return builder.build();
    }

    private StarSystem system(Id id, Fields fields, Map<Id, Map<Id, Integer>> kept) {
        fields.only(SYSTEM_FIELDS);
        StarSystem.Builder builder = StarSystem.builder(id);
        if (fields.has("name")) {
            builder.name(fields.label("name"));
        }
        if (fields.has("position")) {
            double[] at = fields.numbers("position", 3);
            builder.position(new GalacticPos(at[0], at[1], at[2]));
        }
        readComponents(id, fields, kept, builder::component);
        return builder.build();
    }

    private static final Set<String> SURFACE_FIELDS = Set.of("id", "dimension", "box", "arrival", "entry_y", "exit_y",
            "template", "seed", "clock", "weather", "provider", "keep_loaded");

    private static Surface surface(Fields fields) {
        fields.only(SURFACE_FIELDS);
        Surface.Builder builder = Surface
                .builder(fields.has("id") ? fields.id("id") : Surface.MAIN, fields.id("dimension"))
                .heights(fields.whole("entry_y"), fields.whole("exit_y"));
        if (fields.has("box")) {
            int[] box = fields.wholes("box", 6);
            builder.box(new Box(box[0], box[1], box[2], box[3], box[4], box[5]));
        }
        if (fields.has("arrival")) {
            int[] arrival = fields.wholes("arrival", 2);
            builder.arrival(arrival[0], arrival[1]);
        }
        if (fields.has("template")) {
            builder.template(fields.id("template"));
        }
        if (fields.has("seed")) {
            builder.seed(fields.seed("seed"));
        }
        if (fields.has("clock")) {
            builder.clock(fields.law("clock"));
        }
        if (fields.has("weather")) {
            builder.weather(fields.law("weather"));
        }
        if (fields.has("provider")) {
            builder.provider(fields.id("provider"));
        }
        if (fields.has("keep_loaded")) {
            builder.keepLoaded(fields.bool("keep_loaded"));
        }
        return builder.build();
    }

    /** Une loi : {@code {"law": "ns:nom", "params": {…}}}. */
    private static JsonObject law(LawRef law) {
        JsonObject object = new JsonObject();
        object.addProperty("law", law.id().toString());
        object.add("params", JsonParser.parseString(law.paramsJson()));
        return object;
    }

    /** La forme courante, celle que rend aussi le code ; dans un data pack, une version absente vaut zéro. */
    private Motion motion(Fields fields) {
        fields.only(Set.of("type", "version", "params"));
        int version = fields.has("version") ? fields.whole("version") : 0;
        if (version < 0) {
            throw new IllegalArgumentException("field 'motion.version' must not be negative");
        }
        String params = fields.has("params") ? fields.object("params").json().toString() : "{}";
        return motions.current(new Motion(fields.id("type"), params, version));
    }

    private JsonObject motion(Motion motion) {
        JsonObject object = new JsonObject();
        object.addProperty("type", motion.type().toString());
        int version = motion.version() != Motion.CURRENT ? motion.version()
                : motions.type(motion.type()).map(MotionType::version).orElse(0);
        if (version != 0) {
            object.addProperty("version", version);
        }
        object.add("params", JsonParser.parseString(motion.params()));
        return object;
    }

    private void readComponents(Id owner, Fields fields, Map<Id, Map<Id, Integer>> kept,
            java.util.function.BiConsumer<Id, String> into) {
        if (!fields.has("components")) {
            return;
        }
        Fields declared = fields.object("components");
        Fields versions = fields.has("component_versions") ? fields.object("component_versions") : null;
        for (Map.Entry<String, JsonElement> entry : declared.json().entrySet()) {
            Id key;
            try {
                key = Id.parse(entry.getKey());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("field 'components' has an invalid key: " + e.getMessage());
            }
            String json = entry.getValue().toString();
            int version = versions != null && versions.has(entry.getKey()) ? versions.whole(entry.getKey()) : 0;
            ComponentRule rule = components.apply(key).orElse(null);
            String current = rule == null || version > rule.version() ? null : converted(rule, json, version);
            if (current == null) {
                if (version != 0) {
                    kept.computeIfAbsent(owner, o -> new LinkedHashMap<>()).put(key, version);
                }
                into.accept(key, json);
            } else {
                try {
                    rule.check().accept(current);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("component " + key + ": " + e.getMessage());
                }
                into.accept(key, current);
            }
        }
    }

    /** {@code null} si la conversion lève : le composant est alors gardé tel quel, à sa version. */
    private static String converted(ComponentRule rule, String json, int version) {
        if (version == rule.version()) {
            return json;
        }
        try {
            return rule.upgrade().apply(json, version);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void writeComponents(JsonObject root, Set<Id> keys, Function<Id, Optional<String>> value,
            Map<Id, Integer> keptVersions) {
        JsonObject declared = new JsonObject();
        JsonObject versions = new JsonObject();
        keys.stream().sorted().forEach(key -> {
            declared.add(key.toString(), JsonParser.parseString(value.apply(key).orElseThrow()));
            Integer kept = keptVersions.get(key);
            int version = kept != null ? kept : components.apply(key).map(ComponentRule::version).orElse(0);
            if (version != 0) {
                versions.addProperty(key.toString(), version);
            }
        });
        if (declared.size() > 0) {
            root.add("components", declared);
        }
        if (versions.size() > 0) {
            root.add("component_versions", versions);
        }
    }

    private static JsonElement label(Label label) {
        if (label.key().isEmpty()) {
            return new com.google.gson.JsonPrimitive(label.fallback());
        }
        JsonObject object = new JsonObject();
        object.addProperty("key", label.key());
        object.addProperty("fallback", label.fallback());
        return object;
    }

    private static JsonArray numbers(int... values) {
        JsonArray array = new JsonArray();
        for (int value : values) {
            array.add(value);
        }
        return array;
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

        /** Une graine : un entier (dans un {@code long}) ou un texte que {@link Seeds#parse} réduit à une graine. */
        long seed(String name) {
            JsonElement element = get(name);
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                return Seeds.parse(element.getAsString());
            }
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
                try {
                    return element.getAsBigDecimal().toBigIntegerExact().longValueExact();
                } catch (ArithmeticException e) {
                    throw error(name, "must be a whole number that fits in 64 bits, or a text");
                }
            }
            throw error(name, "must be a whole number or a text");
        }

        /** Une loi déclarée par un mod : {@code law} obligatoire, {@code params} un objet, vide s'il manque. */
        LawRef law(String name) {
            Fields object = object(name);
            object.only(Set.of("law", "params"));
            String params = object.has("params") ? object.object("params").json().toString() : "{}";
            return new LawRef(object.id("law"), params);
        }

        boolean bool(String name) {
            JsonElement element = get(name);
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
                throw error(name, "must be true or false");
            }
            return element.getAsBoolean();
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

        /** Un champ de trop est d'ordinaire une faute de frappe : le dire plutôt que l'ignorer. */
        void only(Set<String> known) {
            for (String name : json.keySet()) {
                if (!known.contains(name)) {
                    throw error(name, "is unknown, expected one of " + new java.util.TreeSet<>(known));
                }
            }
        }

        /** Un texte montré tel quel, ou {@code {"key": …, "fallback": …}}. */
        Label label(String name) {
            if (get(name).isJsonObject()) {
                Fields label = object(name);
                label.only(Set.of("key", "fallback"));
                String key = label.text("key");
                return new Label(key, label.has("fallback") ? label.text("fallback") : key);
            }
            return Label.literal(text(name));
        }

        double[] numbers(String name, int size) {
            JsonElement element = get(name);
            if (!element.isJsonArray() || element.getAsJsonArray().size() != size) {
                throw error(name, "must hold " + size + " numbers");
            }
            double[] numbers = new double[size];
            for (int i = 0; i < size; i++) {
                JsonElement value = element.getAsJsonArray().get(i);
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                        || !Double.isFinite(value.getAsDouble())) {
                    throw error(name, "must hold " + size + " finite numbers");
                }
                numbers[i] = value.getAsDouble();
            }
            return numbers;
        }

        int[] wholes(String name, int size) {
            double[] numbers = numbers(name, size);
            int[] wholes = new int[size];
            for (int i = 0; i < size; i++) {
                if (numbers[i] != Math.rint(numbers[i]) || Math.abs(numbers[i]) > 30_000_000) {
                    throw error(name, "must hold whole numbers inside the world limit");
                }
                wholes[i] = (int) numbers[i];
            }
            return wholes;
        }
    }
}
