package fr.eriniumgroup.space.core.flight;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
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
 */
public record FlightZone(Id dimension, Id system, int cellSpacing, int height, double scale, double near, double far) {
    private static final double MAX_SCALE = 10_000;
    private static final Set<String> FIELDS =
            Set.of("format", "dimension", "system", "cell_spacing", "height", "scale", "near", "far");

    /**
     * Refuse une zone qui ne peut pas servir, qu'elle vienne d'un fichier ou du code.
     *
     * @throws IllegalArgumentException avec le nom du champ du fichier qui ne convient pas
     */
    public FlightZone {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(system, "system");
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
                whole(object, "height"), number(object, "scale"), number(object, "near"), number(object, "far"));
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
