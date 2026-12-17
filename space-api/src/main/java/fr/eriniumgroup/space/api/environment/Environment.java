package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;

/** Les conditions en un point. Immuable. */
public interface Environment {

    /** {@return la gravité en m/s²} */
    double gravity();

    /** {@return la pression en kilopascals, zéro dans le vide} */
    double pressure();

    /** {@return la part de chaque gaz, de 0 à 1} */
    Map<Id, Double> composition();

    /** {@return la température en kelvins} */
    double temperature();

    /** {@return le rayonnement en sieverts par heure} */
    double radiation();

    /**
     * {@return une grandeur définie par un mod, vide si personne ne l'a posée}
     *
     * @param key son identifiant
     */
    OptionalDouble value(Id key);

    /** {@return les identifiants des grandeurs définies par des mods} */
    Set<Id> valueKeys();

    /** {@return un builder pour des conditions nouvelles, toutes à zéro : le vide} */
    static Builder builder() {
        return new Builder();
    }

    /** {@return un builder rempli avec ces conditions, pour en changer une partie} */
    default Builder toBuilder() {
        Builder builder = builder().gravity(gravity()).pressure(pressure()).temperature(temperature())
                .radiation(radiation());
        composition().forEach(builder::gas);
        valueKeys().forEach(key -> value(key).ifPresent(v -> builder.value(key, v)));
        return builder;
    }

    /** Construit un {@link Environment}. Non partageable entre fils. */
    final class Builder {
        private double gravity;
        private double pressure;
        private double temperature;
        private double radiation;
        private final Map<Id, Double> composition = new LinkedHashMap<>();
        private final Map<Id, Double> values = new LinkedHashMap<>();

        private Builder() {
        }

        /**
         * {@return ce builder}
         *
         * @param value la gravité en m/s²
         */
        public Builder gravity(double value) {
            gravity = value;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la pression en kilopascals
         */
        public Builder pressure(double value) {
            pressure = value;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la température en kelvins
         */
        public Builder temperature(double value) {
            temperature = value;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value le rayonnement en sieverts par heure
         */
        public Builder radiation(double value) {
            radiation = value;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param gas   le gaz
         * @param share sa part, de 0 à 1 ; zéro le retire
         */
        public Builder gas(Id gas, double share) {
            if (share > 0) {
                composition.put(Objects.requireNonNull(gas, "gas"), share);
            } else {
                composition.remove(gas);
            }
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param key   une grandeur propre à un mod
         * @param value sa valeur
         */
        public Builder value(Id key, double value) {
            values.put(Objects.requireNonNull(key, "key"), value);
            return this;
        }

        /** {@return les conditions} */
        public Environment build() {
            return new BuiltEnvironment(gravity, pressure, Map.copyOf(composition), temperature, radiation,
                    Map.copyOf(values));
        }
    }
}
