package fr.eriniumgroup.space.core.flight;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;

/**
 * La zone de vol d'un système : la dimension où volent ses véhicules, et comment on l'y découpe.
 *
 * @param dimension   la dimension, au sens de Minecraft, faite pour voler
 * @param system      le système dont elle est la zone
 * @param cellSpacing l'écart entre deux cases, en blocs
 * @param height      la hauteur de l'origine d'une case
 * @param scale       les mètres d'espace d'un bloc parcouru par un engin seul
 * @param near        la distance en blocs sous laquelle un engin est à l'échelle un avec un autre
 * @param far         la distance en blocs à partir de laquelle il a toute l'échelle
 * @param grouping    comment ses véhicules se partagent les cases
 */
public record FlightZone(Id dimension, Id system, int cellSpacing, int height, double scale, double near, double far,
        Grouping grouping) {
    private static final double MAX_SCALE = 10_000;
    private static final Set<String> FIELDS = Set.of("format", "dimension", "system", "cell_spacing", "height",
            "scale", "near", "far", "arrangement", "join_distance", "split_distance", "recenter_radius",
            "recenter_height");

    /**
     * Comment les véhicules d'une zone se partagent ses cases. Tout champ absent laisse le réglage du serveur
     * ({@code flight.*}) et le rangement du moteur ({@link FlightGroups}).
     *
     * @param arrangement    un rangement déclaré par un mod, à la place de celui du moteur
     * @param joinDistance   en deçà, en mètres, deux véhicules passent dans la même case
     * @param splitDistance  au-delà, en mètres, ils la quittent
     * @param recenterRadius le plus loin qu'un groupe s'écarte de l'origine de sa case, en blocs
     * @param recenterHeight le plus qu'il s'écarte de la hauteur de sa case, en blocs
     */
    public record Grouping(Optional<Id> arrangement, OptionalDouble joinDistance, OptionalDouble splitDistance,
            OptionalDouble recenterRadius, OptionalDouble recenterHeight) {

        /** Les réglages du serveur et le rangement du moteur. */
        public static final Grouping DEFAULT = new Grouping(Optional.empty(), OptionalDouble.empty(),
                OptionalDouble.empty(), OptionalDouble.empty(), OptionalDouble.empty());

        /**
         * Vérifie les distances.
         *
         * @param arrangement    le rangement
         * @param joinDistance   le rapprochement
         * @param splitDistance  la séparation
         * @param recenterRadius le rayon
         * @param recenterHeight la hauteur
         * @throws IllegalArgumentException si une distance n'est pas positive
         */
        public Grouping {
            Objects.requireNonNull(arrangement, "arrangement");
            positive(joinDistance, "join_distance");
            positive(splitDistance, "split_distance");
            positive(recenterRadius, "recenter_radius");
            positive(recenterHeight, "recenter_height");
        }

        /**
         * {@return un groupement qui ne change que le rangement}
         *
         * @param id le rangement
         */
        public static Grouping of(Id id) {
            return new Grouping(Optional.of(id), OptionalDouble.empty(), OptionalDouble.empty(), OptionalDouble.empty(),
                    OptionalDouble.empty());
        }

        private static void positive(OptionalDouble value, String name) {
            Objects.requireNonNull(value, name);
            if (value.isPresent() && !(value.getAsDouble() > 0 && Double.isFinite(value.getAsDouble()))) {
                throw new IllegalArgumentException("field '" + name + "' must be positive: " + value.getAsDouble());
            }
        }
    }

    /**
     * Une zone qui suit les réglages du serveur pour grouper ses véhicules.
     *
     * @param dimension   la dimension
     * @param system      le système
     * @param cellSpacing l'écart entre deux cases
     * @param height      la hauteur
     * @param scale       les mètres par bloc
     * @param near        la distance à l'échelle un
     * @param far         la distance à pleine échelle
     */
    public FlightZone(Id dimension, Id system, int cellSpacing, int height, double scale, double near, double far) {
        this(dimension, system, cellSpacing, height, scale, near, far, Grouping.DEFAULT);
    }

    /**
     * Refuse une zone qui ne peut pas servir, qu'elle vienne d'un fichier ou du code.
     *
     * @param dimension   la dimension
     * @param system      le système
     * @param cellSpacing l'écart entre deux cases
     * @param height      la hauteur
     * @param scale       les mètres par bloc
     * @param near        la distance à l'échelle un
     * @param far         la distance à pleine échelle
     * @param grouping    le partage des cases
     * @throws IllegalArgumentException avec le nom du champ du fichier qui ne convient pas
     */
    public FlightZone {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(system, "system");
        Objects.requireNonNull(grouping, "grouping");
        // Des engins y sont déplacés d'office et sans pesanteur : jamais dans un monde de Minecraft.
        if (dimension.namespace().equals("minecraft")) {
            throw new IllegalArgumentException("field 'dimension' cannot be " + dimension
                    + ": use a dimension made for flight");
        }
        // Écrit à l'endroit, pour qu'un nombre indéfini soit refusé avec le reste.
        if (!(scale >= 1 && scale <= MAX_SCALE)) {
            throw new IllegalArgumentException("field 'scale' must be between 1 and 10000: " + scale);
        }
        if (!(near > 0 && near < far && Double.isFinite(far))) {
            throw new IllegalArgumentException("field 'near' must be positive and under 'far': near " + near
                    + ", far " + far);
        }
        if (!(cellSpacing >= 2 * far)) {
            throw new IllegalArgumentException("field 'cell_spacing' must be at least twice 'far': " + cellSpacing
                    + " for far " + far);
        }
    }

    /**
     * {@return la zone d'un fichier {@code data/<ns>/eriniumspace/flight/<nom>.json}}
     *
     * @param json le contenu du fichier
     * @throws IllegalArgumentException si le fichier ne se lit pas ou ne convient pas, avec le champ en cause
     */
    public static FlightZone parse(String json) {
        JsonObject object;
        try {
            object = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("not a JSON object", e);
        }
        // Le format d'abord : les champs d'un format inconnu ne disent rien.
        if (number(object, "format") != 1) {
            throw new IllegalArgumentException("unknown format " + object.get("format") + ", expected 'format' 1");
        }
        // Un champ de trop est d'ordinaire une faute de frappe : le dire plutôt que l'ignorer.
        for (String name : object.keySet()) {
            if (!FIELDS.contains(name)) {
                throw new IllegalArgumentException("field '" + name + "' is unknown, expected one of "
                        + new TreeSet<>(FIELDS));
            }
        }
        return new FlightZone(id(object, "dimension"), id(object, "system"), whole(object, "cell_spacing"),
                whole(object, "height"), number(object, "scale"), number(object, "near"), number(object, "far"),
                new Grouping(object.has("arrangement") ? Optional.of(id(object, "arrangement")) : Optional.empty(),
                        optional(object, "join_distance"), optional(object, "split_distance"),
                        optional(object, "recenter_radius"), optional(object, "recenter_height")));
    }

    private static OptionalDouble optional(JsonObject object, String name) {
        return object.has(name) ? OptionalDouble.of(number(object, name)) : OptionalDouble.empty();
    }

    private static JsonElement field(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("field '" + name + "' is missing");
        }
        return element;
    }

    private static Id id(JsonObject object, String name) {
        JsonElement element = field(object, name);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("field '" + name + "' must be a string");
        }
        try {
            return Id.parse(element.getAsString());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("field '" + name + "' is not a valid id: " + e.getMessage(), e);
        }
    }

    private static double number(JsonObject object, String name) {
        JsonElement element = field(object, name);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()
                || !Double.isFinite(element.getAsDouble())) {
            throw new IllegalArgumentException("field '" + name + "' must be a finite number");
        }
        return element.getAsDouble();
    }

    private static int whole(JsonObject object, String name) {
        double value = number(object, name);
        if (value != Math.rint(value) || Math.abs(value) > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("field '" + name + "' must be a whole number");
        }
        return (int) value;
    }
}
