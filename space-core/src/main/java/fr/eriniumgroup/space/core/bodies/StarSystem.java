package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Un système : un repère en mètres placé dans la galaxie. Immuable. */
public interface StarSystem {
    /** Le système qui existe sans qu'on le déclare, au centre de la galaxie. */
    Id DEFAULT = new Id("eriniumspace", "default");

    /** {@return son identifiant} */
    Id id();

    /** {@return son nom} */
    Label name();

    /** {@return sa place dans la galaxie} */
    GalacticPos position();

    /** {@return les identifiants des composants qu'il porte} */
    Set<Id> componentKeys();

    /**
     * {@return le JSON d'un composant, vide s'il ne le porte pas}
     *
     * @param key l'identifiant du composant
     */
    Optional<String> component(Id key);

    /**
     * {@return un builder pour un nouveau système}
     *
     * @param id son identifiant
     */
    static Builder builder(Id id) {
        return new Builder(id);
    }

    /** {@return un builder rempli avec ce système, pour en faire une version modifiée} */
    default Builder toBuilder() {
        Builder builder = builder(id()).name(name()).position(position());
        componentKeys().forEach(key -> component(key).ifPresent(json -> builder.component(key, json)));
        return builder;
    }

    /** Construit un {@link StarSystem}. Non partageable entre fils. */
    final class Builder {
        private final Id id;
        private Label name;
        private GalacticPos position = GalacticPos.ORIGIN;
        private final Map<Id, String> components = new LinkedHashMap<>();

        private Builder(Id id) {
            this.id = Objects.requireNonNull(id, "id");
            this.name = new Label("system." + id.namespace() + "." + id.path(), id.path());
        }

        /**
         * {@return ce builder}
         *
         * @param value le nom ; par défaut la clé {@code system.<namespace>.<chemin>}
         */
        public Builder name(Label value) {
            name = Objects.requireNonNull(value, "name");
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la place dans la galaxie ; par défaut le centre
         */
        public Builder position(GalacticPos value) {
            position = Objects.requireNonNull(value, "position");
            return this;
        }

        /**
         * {@return ce builder, avec ce composant ajouté ou remplacé}
         *
         * @param key  l'identifiant du composant
         * @param json sa valeur
         */
        public Builder component(Id key, String json) {
            components.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(json, "json"));
            return this;
        }

        /**
         * {@return ce builder, sans ce composant}
         *
         * @param key son identifiant
         */
        public Builder withoutComponent(Id key) {
            components.remove(key);
            return this;
        }

        /** {@return le système} */
        public StarSystem build() {
            return new BuiltSystem(id, name, position, Map.copyOf(components));
        }
    }
}
