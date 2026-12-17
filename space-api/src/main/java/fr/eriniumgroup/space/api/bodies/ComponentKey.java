package fr.eriniumgroup.space.api.bodies;

import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import java.util.Objects;
import java.util.Optional;

/**
 * Une donnée typée attachée à un astre ou à un système : atmosphère, ressources, apparence. Le cœur la garde en JSON ;
 * cette clé la lit et l'écrit.
 *
 * <pre>{@code
 * static final ComponentKey<Atmosphere> ATMOSPHERE = new ComponentKey<>(new Id("mymod", "atmosphere"), Atmosphere.CODEC);
 * Optional<Atmosphere> air = ATMOSPHERE.read(body);
 * }</pre>
 *
 * @param <T>   le type de la valeur
 * @param id    l'identifiant sous lequel les data packs l'écrivent
 * @param codec la lecture et l'écriture
 */
public record ComponentKey<T>(Id id, Codec<T> codec) {

    /**
     * Refuse les valeurs nulles.
     *
     * @param id    l'identifiant sous lequel les data packs l'écrivent
     * @param codec la lecture et l'écriture
     */
    public ComponentKey {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(codec, "codec");
    }

    /**
     * {@return la valeur portée par cet astre, vide s'il n'en a pas}
     *
     * @param body l'astre
     * @throws IllegalArgumentException si la valeur ne se lit pas
     */
    public Optional<T> read(Body body) {
        return body.component(id).map(this::decode);
    }

    /**
     * {@return la valeur portée par ce système, vide s'il n'en a pas}
     *
     * @param system le système
     * @throws IllegalArgumentException si la valeur ne se lit pas
     */
    public Optional<T> read(StarSystem system) {
        return system.component(id).map(this::decode);
    }

    /**
     * {@return la valeur écrite en JSON}
     *
     * @param value la valeur
     * @throws IllegalArgumentException si le codec la refuse
     */
    public String encode(T value) {
        return codec.encodeStart(JsonOps.INSTANCE, value).result().orElseThrow(() -> new IllegalArgumentException("cannot write component " + id)).toString();
    }

    /**
     * {@return la valeur lue depuis son JSON}
     *
     * @param json le texte
     * @throws IllegalArgumentException s'il ne se lit pas
     */
    public T decode(String json) {
        try {
            return codec.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).result()
                    .orElseThrow(() -> new IllegalArgumentException("invalid component " + id + ": " + json));
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("invalid component " + id + ": " + json, e);
        }
    }

    /**
     * {@return le builder, avec cette valeur posée}
     *
     * @param builder l'astre en construction
     * @param value   la valeur
     */
    public Body.Builder set(Body.Builder builder, T value) {
        return builder.component(id, encode(value));
    }

    /**
     * {@return le builder, avec cette valeur posée}
     *
     * @param builder le système en construction
     * @param value   la valeur
     */
    public StarSystem.Builder set(StarSystem.Builder builder, T value) {
        return builder.component(id, encode(value));
    }
}
