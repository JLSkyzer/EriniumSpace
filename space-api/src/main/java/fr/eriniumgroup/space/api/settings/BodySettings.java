package fr.eriniumgroup.space.api.settings;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import fr.eriniumgroup.space.api.bodies.ComponentKey;
import fr.eriniumgroup.space.core.Id;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Les réglages propres à un astre : le composant {@code eriniumspace:settings}, un objet JSON de la clé à la valeur.
 *
 * <pre>{@code
 * "components": {"eriniumspace:settings": {"environment.thermal.coldBelowKelvin": 150, "environment.apply.gravity": "ON"}}
 * }</pre>
 *
 * <p>Ils valent à la surface de l'astre et dans l'espace où il domine ; ceux d'une étoile valent aussi pour ce qu'elle
 * envoie ({@code weather.solar.*}). Seuls les réglages {@linkplain SettingsService#byPlace par lieu} sont lus : une clé
 * inconnue, d'un autre réglage ou d'une valeur fausse est ignorée, et le journal le dit une fois.
 *
 * @param values la valeur de chaque clé : {@link Boolean}, {@link Number}, {@link String} ou liste de chaînes
 */
public record BodySettings(Map<String, Object> values) {

    /** L'identifiant du composant. */
    public static final Id COMPONENT = new Id("eriniumspace", "settings");

    /** Lit et écrit les réglages d'un astre ; une valeur qui n'est ni un nombre, ni un texte, ni une liste est une erreur. */
    public static final Codec<BodySettings> CODEC = Codec.PASSTHROUGH.comapFlatMap(dynamic -> {
        try {
            return DataResult.success(read(dynamic.convert(JsonOps.INSTANCE).getValue()));
        } catch (IllegalArgumentException e) {
            return DataResult.error(e::getMessage);
        }
    }, value -> new Dynamic<>(JsonOps.INSTANCE, value.write()));

    /** La clé. */
    public static final ComponentKey<BodySettings> KEY = new ComponentKey<>(COMPONENT, CODEC);

    /**
     * Copie les valeurs et refuse celles d'un autre genre.
     *
     * @param values la valeur de chaque clé
     * @throws IllegalArgumentException si une valeur n'est ni un booléen, ni un nombre, ni un texte, ni une liste de
     *                                  textes
     */
    public BodySettings {
        Map<String, Object> copy = new LinkedHashMap<>();
        values.forEach((path, value) -> copy.put(path, copyOf(path, value)));
        values = Collections.unmodifiableMap(copy);
    }

    /**
     * {@return les réglages lus d'un texte JSON}
     *
     * @param json l'objet
     * @throws IllegalArgumentException s'il ne se lit pas
     */
    public static BodySettings parse(String json) {
        return read(JsonParser.parseString(json));
    }

    private static Object copyOf(String path, Object value) {
        if (value instanceof Boolean || value instanceof Number || value instanceof String) {
            return value;
        }
        if (value instanceof List<?> list && list.stream().allMatch(String.class::isInstance)) {
            return List.copyOf(list);
        }
        throw new IllegalArgumentException("invalid value of " + path + ": " + value);
    }

    private static BodySettings read(JsonElement json) {
        if (!json.isJsonObject()) {
            throw new IllegalArgumentException("body settings are an object, not " + json);
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
            values.put(entry.getKey(), value(entry.getKey(), entry.getValue()));
        }
        return new BodySettings(values);
    }

    private static Object value(String path, JsonElement json) {
        if (json instanceof JsonPrimitive primitive) {
            if (primitive.isBoolean()) {
                return primitive.getAsBoolean();
            }
            if (primitive.isString()) {
                return primitive.getAsString();
            }
            return primitive.getAsDouble();
        }
        if (json instanceof JsonArray array) {
            List<String> list = new ArrayList<>();
            for (JsonElement each : array) {
                if (!(each instanceof JsonPrimitive text) || !text.isString()) {
                    throw new IllegalArgumentException("invalid value of " + path + ": " + json);
                }
                list.add(text.getAsString());
            }
            return list;
        }
        throw new IllegalArgumentException("invalid value of " + path + ": " + json);
    }

    private JsonElement write() {
        JsonObject object = new JsonObject();
        values.forEach((path, value) -> {
            if (value instanceof Boolean bool) {
                object.addProperty(path, bool);
            } else if (value instanceof Number number) {
                object.addProperty(path, number);
            } else if (value instanceof String text) {
                object.addProperty(path, text);
            } else {
                JsonArray array = new JsonArray();
                ((List<?>) value).forEach(each -> array.add((String) each));
                object.add(path, array);
            }
        });
        return object;
    }
}
