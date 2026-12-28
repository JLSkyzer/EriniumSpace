package fr.eriniumgroup.space.api.environment;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** The JSON form of {@link BodyEnvironment}: unknown fields and values of the wrong type are refused. */
final class BodyEnvironmentJson {
    private BodyEnvironmentJson() {
    }

    static BodyEnvironment read(JsonElement json) {
        JsonObject root = object(json, "the environment", Set.of("atmosphere", "albedo", "greenhouse",
                "background_radiation", "magnetic_shield", "altitude", "zero_y", "sky"));
        BodyEnvironment.Builder builder = BodyEnvironment.builder()
                .albedo(number(root, "albedo", 0))
                .greenhouse(number(root, "greenhouse", 0))
                .backgroundRadiation(number(root, "background_radiation", 0))
                .magneticShield(number(root, "magnetic_shield", 0));
        if (root.has("atmosphere")) {
            builder.atmosphere(atmosphere(root.get("atmosphere")));
        }
        if (root.has("altitude")) {
            builder.altitude(law(root.get("altitude"), "altitude"));
        }
        if (root.has("zero_y")) {
            builder.zeroY(required(root, "zero_y"));
        }
        if (root.has("sky")) {
            builder.sky(law(root.get("sky"), "sky"));
        }
        return builder.build();
    }

    private static AtmosphereProfile atmosphere(JsonElement json) {
        JsonObject air = object(json, "atmosphere",
                Set.of("surface_pressure", "scale_height", "ceiling", "composition", "surface_temperature"));
        Map<Id, Double> composition = new LinkedHashMap<>();
        if (air.has("composition")) {
            JsonObject gases = object(air.get("composition"), "composition", null);
            for (String gas : gases.keySet()) {
                composition.put(Id.parse(gas), required(gases, gas));
            }
        }
        return new AtmosphereProfile(required(air, "surface_pressure"), number(air, "scale_height", 0),
                number(air, "ceiling", Double.POSITIVE_INFINITY), composition,
                number(air, "surface_temperature", Double.NaN));
    }

    private static LawRef law(JsonElement json, String what) {
        JsonObject law = object(json, what, Set.of("law", "params"));
        JsonElement id = law.get("law");
        if (id == null || !id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(what + " needs a 'law' identifier");
        }
        JsonElement params = law.has("params") ? law.get("params") : new JsonObject();
        return new LawRef(Id.parse(id.getAsString()), object(params, "params", null).toString());
    }

    /** With {@code fields} {@code null}, the keys are free. */
    private static JsonObject object(JsonElement json, String what, Set<String> fields) {
        if (!json.isJsonObject()) {
            throw new IllegalArgumentException(what + " must be an object: " + json);
        }
        JsonObject object = json.getAsJsonObject();
        if (fields != null) {
            for (String name : object.keySet()) {
                if (!fields.contains(name)) {
                    throw new IllegalArgumentException("unknown field '" + name + "' in " + what);
                }
            }
        }
        return object;
    }

    private static double number(JsonObject object, String name, double otherwise) {
        return object.has(name) ? required(object, name) : otherwise;
    }

    private static double required(JsonObject object, String name) {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("field '" + name + "' must be a number");
        }
        return value.getAsDouble();
    }

    static JsonElement write(BodyEnvironment value) {
        JsonObject root = new JsonObject();
        AtmosphereProfile air = value.atmosphere();
        if (!air.equals(AtmosphereProfile.NONE)) {
            JsonObject atmosphere = new JsonObject();
            atmosphere.addProperty("surface_pressure", air.surfacePressureKpa());
            atmosphere.addProperty("scale_height", air.scaleHeight());
            if (Double.isFinite(air.ceiling())) {
                atmosphere.addProperty("ceiling", air.ceiling());
            }
            if (!air.composition().isEmpty()) {
                JsonObject composition = new JsonObject();
                air.composition().forEach((gas, share) -> composition.addProperty(gas.toString(), share));
                atmosphere.add("composition", composition);
            }
            if (!Double.isNaN(air.surfaceTemperatureK())) {
                atmosphere.addProperty("surface_temperature", air.surfaceTemperatureK());
            }
            root.add("atmosphere", atmosphere);
        }
        addUnlessZero(root, "albedo", value.albedo());
        addUnlessZero(root, "greenhouse", value.greenhouse());
        addUnlessZero(root, "background_radiation", value.backgroundRadiation());
        addUnlessZero(root, "magnetic_shield", value.magneticShield());
        value.altitude().ifPresent(law -> root.add("altitude", written(law)));
        value.zeroY().ifPresent(y -> root.addProperty("zero_y", y));
        value.sky().ifPresent(law -> root.add("sky", written(law)));
        return root;
    }

    private static JsonObject written(LawRef law) {
        JsonObject written = new JsonObject();
        written.addProperty("law", law.id().toString());
        written.add("params", JsonParser.parseString(law.paramsJson()));
        return written;
    }

    private static void addUnlessZero(JsonObject object, String name, double value) {
        if (value != 0) {
            object.addProperty(name, value);
        }
    }
}
