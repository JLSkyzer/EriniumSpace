package fr.eriniumgroup.space.api.bodies;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Comment on entre chez un astre et en sort : le composant {@code eriniumspace:atmosphere_entry}. Tout champ absent
 * laisse le réglage du serveur ({@code flight.entry*}). Un écouteur d'{@code AtmosphereEntryEvent} ou
 * d'{@code AtmosphereExitEvent} a le dernier mot.
 *
 * <p>Dans un data pack, tous les champs sont facultatifs et un champ inconnu est refusé :
 *
 * <pre>{@code
 * "components": {"eriniumspace:atmosphere_entry": {
 *     "factor": 1.5, "speed": 40, "level": false, "surface": "mymod:base",
 *     "effect": "mymod:plasma", "veil_ticks": 80}}
 * }</pre>
 *
 * @param factor    un engin en vol à moins de tant de rayons du centre de l'astre y entre
 * @param speed     la vitesse la plus rapide, vers le bas, qu'un engin garde en arrivant, en mètres par seconde
 * @param level     si l'engin est remis à plat, cap gardé, en arrivant
 * @param surface   la surface où descend un engin venu du vol ; sans elle, {@code main}, puis la première qui a un monde
 * @param effect    le voile des entrées et des sorties ({@code PassageVeil}) ; sans lui, {@code eriniumspace:atmosphere}
 * @param veilTicks les ticks que le passage attend au moins ({@code TransitRequest.minimumTicks})
 */
public record AtmosphereEntry(OptionalDouble factor, OptionalDouble speed, Optional<Boolean> level, Optional<Id> surface,
        Optional<Id> effect, OptionalInt veilTicks) {

    /** Un astre qui n'écrit rien : les réglages du serveur. */
    public static final AtmosphereEntry DEFAULT = builder().build();

    /** Lit et écrit la forme ci-dessus ; une valeur fausse est une erreur. */
    public static final Codec<AtmosphereEntry> CODEC = Codec.PASSTHROUGH.comapFlatMap(dynamic -> {
        try {
            return DataResult.success(read(dynamic.convert(JsonOps.INSTANCE).getValue()));
        } catch (IllegalArgumentException e) {
            return DataResult.error(e::getMessage);
        }
    }, value -> new Dynamic<>(JsonOps.INSTANCE, write(value)));

    /** La clé du composant. */
    public static final ComponentKey<AtmosphereEntry> KEY =
            new ComponentKey<>(new Id("eriniumspace", "atmosphere_entry"), CODEC);

    /**
     * Vérifie les valeurs.
     *
     * @param factor    le seuil d'entrée en rayons
     * @param speed     la vitesse d'arrivée la plus rapide
     * @param level     la remise à plat
     * @param surface   la surface préférée
     * @param effect    le voile
     * @param veilTicks les ticks du voile
     * @throws IllegalArgumentException si une valeur est impossible
     */
    public AtmosphereEntry {
        Objects.requireNonNull(factor, "factor");
        Objects.requireNonNull(speed, "speed");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(surface, "surface");
        Objects.requireNonNull(effect, "effect");
        Objects.requireNonNull(veilTicks, "veilTicks");
        if (factor.isPresent() && !(factor.getAsDouble() > 0 && Double.isFinite(factor.getAsDouble()))) {
            throw new IllegalArgumentException("factor must be positive: " + factor.getAsDouble());
        }
        if (speed.isPresent() && !(speed.getAsDouble() >= 0 && Double.isFinite(speed.getAsDouble()))) {
            throw new IllegalArgumentException("speed must not be negative: " + speed.getAsDouble());
        }
        if (veilTicks.isPresent() && veilTicks.getAsInt() < 0) {
            throw new IllegalArgumentException("veil_ticks must not be negative: " + veilTicks.getAsInt());
        }
    }

    /** {@return un builder où rien n'est écrit} */
    public static Builder builder() {
        return new Builder();
    }

    private static AtmosphereEntry read(JsonElement json) {
        if (!json.isJsonObject()) {
            throw new IllegalArgumentException("atmosphere_entry must be an object: " + json);
        }
        JsonObject object = json.getAsJsonObject();
        for (String name : object.keySet()) {
            if (!Set.of("factor", "speed", "level", "surface", "effect", "veil_ticks").contains(name)) {
                throw new IllegalArgumentException("unknown field '" + name + "' in atmosphere_entry");
            }
        }
        Builder builder = builder();
        if (object.has("factor")) {
            builder.factor(value(object, "factor").getAsDouble());
        }
        if (object.has("speed")) {
            builder.speed(value(object, "speed").getAsDouble());
        }
        if (object.has("level")) {
            JsonPrimitive level = value(object, "level");
            if (!level.isBoolean()) {
                throw new IllegalArgumentException("field 'level' must be true or false");
            }
            builder.level(level.getAsBoolean());
        }
        if (object.has("surface")) {
            builder.surface(Id.parse(value(object, "surface").getAsString()));
        }
        if (object.has("effect")) {
            builder.effect(Id.parse(value(object, "effect").getAsString()));
        }
        if (object.has("veil_ticks")) {
            builder.veilTicks(value(object, "veil_ticks").getAsInt());
        }
        return builder.build();
    }

    private static JsonPrimitive value(JsonObject object, String name) {
        if (!object.get(name).isJsonPrimitive()) {
            throw new IllegalArgumentException("field '" + name + "' must be a plain value");
        }
        return object.getAsJsonPrimitive(name);
    }

    private static JsonElement write(AtmosphereEntry entry) {
        JsonObject object = new JsonObject();
        entry.factor.ifPresent(value -> object.addProperty("factor", value));
        entry.speed.ifPresent(value -> object.addProperty("speed", value));
        entry.level.ifPresent(value -> object.addProperty("level", value));
        entry.surface.ifPresent(value -> object.addProperty("surface", value.toString()));
        entry.effect.ifPresent(value -> object.addProperty("effect", value.toString()));
        entry.veilTicks.ifPresent(value -> object.addProperty("veil_ticks", value));
        return object;
    }

    /** Construit un {@link AtmosphereEntry}. */
    public static final class Builder {
        private OptionalDouble factor = OptionalDouble.empty();
        private OptionalDouble speed = OptionalDouble.empty();
        private Optional<Boolean> level = Optional.empty();
        private Optional<Id> surface = Optional.empty();
        private Optional<Id> effect = Optional.empty();
        private OptionalInt veilTicks = OptionalInt.empty();

        private Builder() {
        }

        /**
         * {@return ce builder}
         *
         * @param value le seuil d'entrée en rayons de l'astre
         */
        public Builder factor(double value) {
            factor = OptionalDouble.of(value);
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la vitesse d'arrivée la plus rapide, en mètres par seconde
         */
        public Builder speed(double value) {
            speed = OptionalDouble.of(value);
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value si l'engin est remis à plat en arrivant
         */
        public Builder level(boolean value) {
            level = Optional.of(value);
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la surface où descend un engin venu du vol
         */
        public Builder surface(Id value) {
            surface = Optional.of(value);
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value le voile des entrées et des sorties
         */
        public Builder effect(Id value) {
            effect = Optional.of(value);
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value les ticks que le passage attend au moins
         */
        public Builder veilTicks(int value) {
            veilTicks = OptionalInt.of(value);
            return this;
        }

        /** {@return la valeur} */
        public AtmosphereEntry build() {
            return new AtmosphereEntry(factor, speed, level, surface, effect, veilTicks);
        }
    }
}
