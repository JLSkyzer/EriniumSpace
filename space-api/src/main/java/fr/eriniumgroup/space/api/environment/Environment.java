package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * Les conditions en un point. Immuable.
 *
 * <p>Toutes les grandeurs ont une valeur, mais elles ne sont pas toutes <b>dites</b> : là où rien ne parle d'une
 * pression, {@link #pressure} rend zéro sans que ce soit un vide, et {@link #says} le distingue. Deux conditions de
 * mêmes valeurs sont égales, qu'elles les disent ou non.
 */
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

    /**
     * {@return vrai si ces conditions disent cette grandeur} Une grandeur qui n'est pas dite se lit zéro.
     *
     * @param quantity {@link Contribution#GRAVITY}, {@link Contribution#PRESSURE}, {@link Contribution#TEMPERATURE},
     *                 {@link Contribution#RADIATION}, {@link Contribution#COMPOSITION}, ou l'identifiant d'une grandeur
     *                 d'un mod
     */
    default boolean says(Id quantity) {
        return quantity.equals(Contribution.GRAVITY) || quantity.equals(Contribution.PRESSURE)
                || quantity.equals(Contribution.TEMPERATURE) || quantity.equals(Contribution.RADIATION)
                || quantity.equals(Contribution.COMPOSITION) || value(quantity).isPresent();
    }

    /**
     * {@return un builder pour des conditions nouvelles, toutes à zéro et dont aucune n'est dite} Ce qu'on y pose est
     * dit : {@code builder().pressure(0)} dit le vide.
     */
    static Builder builder() {
        return new Builder();
    }

    /** {@return un builder rempli avec ces conditions, pour en changer une partie} */
    default Builder toBuilder() {
        Builder builder = builder().gravity(gravity()).pressure(pressure()).temperature(temperature())
                .radiation(radiation());
        composition().forEach(builder::gas);
        valueKeys().forEach(key -> value(key).ifPresent(v -> builder.value(key, v)));
        if (says(Contribution.COMPOSITION)) {
            builder.composition(composition());
        }
        for (Id quantity : List.of(Contribution.GRAVITY, Contribution.PRESSURE, Contribution.TEMPERATURE,
                Contribution.RADIATION, Contribution.COMPOSITION)) {
            if (!says(quantity)) {
                builder.leaveUnsaid(quantity);
            }
        }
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
        private final Set<Id> said = new HashSet<>();

        private Builder() {
        }

        /**
         * {@return ce builder}
         *
         * @param value la gravité en m/s²
         */
        public Builder gravity(double value) {
            gravity = value;
            said.add(Contribution.GRAVITY);
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la pression en kilopascals
         */
        public Builder pressure(double value) {
            pressure = value;
            said.add(Contribution.PRESSURE);
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la température en kelvins
         */
        public Builder temperature(double value) {
            temperature = value;
            said.add(Contribution.TEMPERATURE);
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value le rayonnement en sieverts par heure
         */
        public Builder radiation(double value) {
            radiation = value;
            said.add(Contribution.RADIATION);
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param gas   le gaz
         * @param share sa part, de 0 à 1 ; zéro le retire
         */
        public Builder gas(Id gas, double share) {
            said.add(Contribution.COMPOSITION);
            if (share > 0) {
                composition.put(Objects.requireNonNull(gas, "gas"), share);
            } else {
                composition.remove(gas);
            }
            return this;
        }

        /**
         * {@return ce builder} La composition entière est remplacée et dite, même vide.
         *
         * @param shares la part de chaque gaz, de 0 à 1 ; les parts nulles sont ignorées
         */
        public Builder composition(Map<Id, Double> shares) {
            composition.clear();
            shares.forEach(this::gas);
            said.add(Contribution.COMPOSITION);
            return this;
        }

        /**
         * {@return ce builder} La grandeur n'est plus dite : une zone faite de ces conditions n'en parlera pas. Sa
         * valeur reste lisible ; celle d'une grandeur d'un mod est retirée.
         *
         * @param quantity {@link Contribution#GRAVITY} et les autres, ou l'identifiant d'une grandeur d'un mod
         */
        public Builder leaveUnsaid(Id quantity) {
            said.remove(Objects.requireNonNull(quantity, "quantity"));
            values.remove(quantity);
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
                    Map.copyOf(values), Set.copyOf(said));
        }
    }
}
