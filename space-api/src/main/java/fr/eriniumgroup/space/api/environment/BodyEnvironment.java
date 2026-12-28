package fr.eriniumgroup.space.api.environment;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import fr.eriniumgroup.space.api.bodies.ComponentKey;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * What a body is like for those who are on or around it: the component {@code eriniumspace:environment} of a body. The
 * engine gives no body any value: a mod or a data pack declares them. Immutable.
 *
 * <p>In a data pack, every field is optional and an unknown field is refused:
 *
 * <pre>{@code
 * "components": {"eriniumspace:environment": {
 *     "atmosphere": {"surface_pressure": 101.325, "scale_height": 8500, "ceiling": 40000,
 *                    "composition": {"mymod:oxygen": 0.21}, "surface_temperature": 288},
 *     "albedo": 0.3, "greenhouse": 33, "background_radiation": 0.0000001, "magnetic_shield": 0.9,
 *     "altitude": {"law": "eriniumspace:exponential_fade", "params": {"near": 50, "far": 150, "scale": 20}},
 *     "zero_y": 63, "sky": {"law": "eriniumspace:daylight", "params": {"night_degrees": -12}}}}
 * }</pre>
 *
 * @param atmosphere          the air; {@link AtmosphereProfile#NONE} for none
 * @param albedo              the share of the light it reflects, from 0 to 1
 * @param greenhouse          the kelvins its atmosphere adds to its temperature
 * @param backgroundRadiation the radiation of the body itself, in sieverts per hour
 * @param magneticShield      the share of the radiation from outside its magnetic field stops, from 0 to 1
 * @param altitude            the law that turns the height in its world into an altitude; empty: the altitude is the
 *                            height
 * @param zeroY               the Y of its world at altitude zero; empty: the sea level of the world
 * @param sky                 the law of what can be seen of the sky from its ground
 *                            ({@code fr.eriniumgroup.space.core.environment.SkyVisibility}); empty: the engine's,
 *                            {@code eriniumspace:daylight}
 */
public record BodyEnvironment(AtmosphereProfile atmosphere, double albedo, double greenhouse,
        double backgroundRadiation, double magneticShield, Optional<LawRef> altitude, OptionalDouble zeroY,
        Optional<LawRef> sky) {

    /** Reads and writes the form shown above. Stricter than a record codec: a bad value is an error, never ignored. */
    public static final Codec<BodyEnvironment> CODEC = Codec.PASSTHROUGH.comapFlatMap(dynamic -> {
        try {
            JsonElement json = dynamic.convert(JsonOps.INSTANCE).getValue();
            return DataResult.success(BodyEnvironmentJson.read(json));
        } catch (IllegalArgumentException e) {
            return DataResult.error(e::getMessage);
        }
    }, value -> new Dynamic<>(JsonOps.INSTANCE, BodyEnvironmentJson.write(value)));

    /**
     * The key of the component. Version 2, which added {@code sky}; the older versions, and a data pack that writes no
     * version (read as 0), have the same shape without it.
     */
    public static final ComponentKey<BodyEnvironment> KEY = new ComponentKey<>(new Id("eriniumspace", "environment"),
            CODEC, 2, (json, fromVersion) -> json);

    /**
     * Checks the values.
     *
     * @param atmosphere          the air
     * @param albedo              the share of the light it reflects
     * @param greenhouse          the kelvins its atmosphere adds
     * @param backgroundRadiation its own radiation, in sieverts per hour
     * @param magneticShield      the share of outside radiation it stops
     * @param altitude            its altitude law
     * @param zeroY               the Y at altitude zero
     * @param sky                 its sky visibility law
     * @throws IllegalArgumentException if a value is impossible
     */
    public BodyEnvironment {
        Objects.requireNonNull(atmosphere, "atmosphere");
        Objects.requireNonNull(altitude, "altitude");
        Objects.requireNonNull(zeroY, "zeroY");
        Objects.requireNonNull(sky, "sky");
        require(albedo >= 0 && albedo <= 1, "albedo must be between 0 and 1", albedo);
        require(greenhouse >= 0 && Double.isFinite(greenhouse), "greenhouse must not be negative", greenhouse);
        require(backgroundRadiation >= 0 && Double.isFinite(backgroundRadiation),
                "background_radiation must not be negative", backgroundRadiation);
        require(magneticShield >= 0 && magneticShield <= 1, "magnetic_shield must be between 0 and 1", magneticShield);
        require(zeroY.isEmpty() || Double.isFinite(zeroY.getAsDouble()), "zero_y must be finite",
                zeroY.orElse(0));
    }

    private static void require(boolean condition, String message, double value) {
        if (!condition) {
            throw new IllegalArgumentException(message + ": " + value);
        }
    }

    /** {@return a builder for a body with nothing: no air, no radiation, the identity altitude law} */
    public static Builder builder() {
        return new Builder();
    }

    /** {@return a builder filled with these values, to change some of them} */
    public Builder toBuilder() {
        Builder builder = builder().atmosphere(atmosphere).albedo(albedo).greenhouse(greenhouse)
                .backgroundRadiation(backgroundRadiation).magneticShield(magneticShield);
        altitude.ifPresent(builder::altitude);
        zeroY.ifPresent(builder::zeroY);
        sky.ifPresent(builder::sky);
        return builder;
    }

    /** Builds a {@link BodyEnvironment}. Not shareable between threads. */
    public static final class Builder {
        private AtmosphereProfile atmosphere = AtmosphereProfile.NONE;
        private double albedo;
        private double greenhouse;
        private double backgroundRadiation;
        private double magneticShield;
        private LawRef altitude;
        private OptionalDouble zeroY = OptionalDouble.empty();
        private LawRef sky;

        private Builder() {
        }

        /**
         * {@return this builder}
         *
         * @param value the air
         */
        public Builder atmosphere(AtmosphereProfile value) {
            atmosphere = Objects.requireNonNull(value, "atmosphere");
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param value the share of the light it reflects, from 0 to 1
         */
        public Builder albedo(double value) {
            albedo = value;
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param value the kelvins its atmosphere adds
         */
        public Builder greenhouse(double value) {
            greenhouse = value;
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param value its own radiation, in sieverts per hour
         */
        public Builder backgroundRadiation(double value) {
            backgroundRadiation = value;
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param value the share of outside radiation it stops, from 0 to 1
         */
        public Builder magneticShield(double value) {
            magneticShield = value;
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param value its altitude law
         */
        public Builder altitude(LawRef value) {
            altitude = Objects.requireNonNull(value, "altitude");
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param value the Y of its world at altitude zero
         */
        public Builder zeroY(double value) {
            zeroY = OptionalDouble.of(value);
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param value the law of what can be seen of its sky
         */
        public Builder sky(LawRef value) {
            sky = Objects.requireNonNull(value, "sky");
            return this;
        }

        /**
         * {@return the values}
         *
         * @throws IllegalArgumentException if a value is impossible
         */
        public BodyEnvironment build() {
            return new BodyEnvironment(atmosphere, albedo, greenhouse, backgroundRadiation, magneticShield,
                    Optional.ofNullable(altitude), zeroY, Optional.ofNullable(sky));
        }
    }
}
