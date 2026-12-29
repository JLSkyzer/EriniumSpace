package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.motion.Motion;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Un astre, ou tout corps fixe de l'univers : étoile, planète, lune, barycentre, trou noir, mégastructure. Immuable :
 * pour le changer, en construire une version et la reposer par le service des astres.
 *
 * <p>Ce que le moteur n'interprète pas (atmosphère, anneaux, texture, ressources) se range dans des composants, chacun
 * sous l'identifiant de qui le définit.
 */
public interface Body {
    /** Type conseillé d'une étoile. */
    Id STAR = new Id("eriniumspace", "star");
    /** Type conseillé d'une planète. */
    Id PLANET = new Id("eriniumspace", "planet");
    /** Type conseillé d'une lune. */
    Id MOON = new Id("eriniumspace", "moon");

    /** {@return son identifiant} */
    Id id();

    /** {@return son nom} */
    Label name();

    /** {@return son type, libre : le moteur n'en tire aucune règle} */
    Id type();

    /** {@return l'astre autour duquel il se meut, vide s'il se meut autour de l'origine de son système} */
    Optional<Id> parent();

    /** {@return son système} */
    Id system();

    /** {@return son mouvement autour de son parent, ou de l'origine du système} */
    Motion motion();

    /** {@return son rayon en mètres} */
    double radius();

    /** {@return la gravité à sa surface en m/s², zéro pour aucune} */
    double gravity();

    /** {@return le rayon en mètres dans lequel il domine, zéro pour jamais} */
    double sphereOfInfluence();

    /** {@return la durée de son jour en secondes d'univers, zéro s'il ne tourne pas} */
    double rotationPeriod();

    /** {@return la lumière qu'il émet, relative à une étoile ordinaire qui vaut un ; zéro s'il n'éclaire pas} */
    double luminosity();

    /** {@return ses surfaces posables, dans l'ordre de leur déclaration} */
    List<Surface> surfaces();

    /** {@return les identifiants des composants qu'il porte} */
    Set<Id> componentKeys();

    /**
     * {@return le JSON d'un composant, vide s'il ne le porte pas}
     *
     * @param key l'identifiant du composant
     */
    Optional<String> component(Id key);

    /**
     * {@return la surface de cet identifiant}
     *
     * @param surface l'identifiant de la surface
     */
    default Optional<Surface> surface(Id surface) {
        return surfaces().stream().filter(s -> s.id().equals(surface)).findFirst();
    }

    /**
     * {@return un builder pour un nouvel astre}
     *
     * @param id son identifiant
     */
    static Builder builder(Id id) {
        return new Builder(id);
    }

    /** {@return un builder rempli avec cet astre, pour en faire une version modifiée} */
    default Builder toBuilder() {
        Builder builder = builder(id()).name(name()).type(type()).system(system()).motion(motion()).radius(radius())
                .gravity(gravity()).sphereOfInfluence(sphereOfInfluence()).rotationPeriod(rotationPeriod())
                .luminosity(luminosity());
        parent().ifPresent(builder::parent);
        surfaces().forEach(builder::surface);
        componentKeys().forEach(key -> component(key).ifPresent(json -> builder.component(key, json)));
        return builder;
    }

    /** Construit un {@link Body}. Non partageable entre fils. */
    final class Builder {
        private final Id id;
        private Label name;
        private Id type = PLANET;
        private Id parent;
        private Id system = StarSystem.DEFAULT;
        private Motion motion = Motion.still();
        private double radius;
        private double gravity;
        private double sphereOfInfluence;
        private double rotationPeriod;
        private double luminosity;
        private final Map<Id, Surface> surfaces = new LinkedHashMap<>();
        private final Map<Id, String> components = new LinkedHashMap<>();

        private Builder(Id id) {
            this.id = Objects.requireNonNull(id, "id");
            this.name = new Label("body." + id.namespace() + "." + id.path(), id.path());
        }

        /**
         * {@return ce builder}
         *
         * @param value le nom ; par défaut la clé {@code body.<namespace>.<chemin>}
         */
        public Builder name(Label value) {
            name = Objects.requireNonNull(value, "name");
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value le type ; par défaut {@link Body#PLANET}
         */
        public Builder type(Id value) {
            type = Objects.requireNonNull(value, "type");
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value le parent, ou {@code null} pour aucun, le défaut
         */
        public Builder parent(Id value) {
            parent = value;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value le système ; par défaut {@link StarSystem#DEFAULT}. Un astre et son parent sont du même.
         */
        public Builder system(Id value) {
            system = Objects.requireNonNull(value, "system");
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value le mouvement ; par défaut l'immobilité
         */
        public Builder motion(Motion value) {
            motion = Objects.requireNonNull(value, "motion");
            return this;
        }

        /**
         * {@return ce builder} Obligatoire.
         *
         * @param meters le rayon, strictement positif
         */
        public Builder radius(double meters) {
            radius = meters;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la gravité de surface en m/s² ; par défaut zéro ; négative, elle repousse
         */
        public Builder gravity(double value) {
            gravity = value;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param meters le rayon d'influence ; par défaut zéro
         */
        public Builder sphereOfInfluence(double meters) {
            sphereOfInfluence = meters;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param seconds la durée du jour ; par défaut zéro ; négative, l'astre tourne à l'envers
         */
        public Builder rotationPeriod(double seconds) {
            rotationPeriod = seconds;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la lumière émise ; par défaut zéro
         */
        public Builder luminosity(double value) {
            luminosity = value;
            return this;
        }

        /**
         * {@return ce builder, avec cette surface ajoutée, ou remplacée si son identifiant existe}
         *
         * @param value la surface
         */
        public Builder surface(Surface value) {
            surfaces.put(value.id(), value);
            return this;
        }

        /**
         * {@return ce builder, sans cette surface}
         *
         * @param surface son identifiant
         */
        public Builder withoutSurface(Id surface) {
            surfaces.remove(surface);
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

        /**
         * {@return l'astre}
         *
         * @throws IllegalArgumentException si le rayon n'est pas positif, si la sphère d'influence ou la lumière est
         *                                  négative, si une grandeur est infinie ou indéfinie, ou si l'astre est son
         *                                  propre parent
         */
        public Body build() {
            require(radius > 0 && Double.isFinite(radius), "radius must be positive");
            require(Double.isFinite(gravity), "gravity must be finite");
            requireAtLeastZero(sphereOfInfluence, "sphere_of_influence");
            require(Double.isFinite(rotationPeriod), "rotation_period must be finite");
            requireAtLeastZero(luminosity, "luminosity");
            require(!id.equals(parent), "a body cannot be its own parent");
            return new BuiltBody(id, name, type, Optional.ofNullable(parent), system, motion, radius, gravity,
                    sphereOfInfluence, rotationPeriod, luminosity, List.copyOf(surfaces.values()),
                    Map.copyOf(components));
        }

        private void requireAtLeastZero(double value, String what) {
            require(value >= 0 && Double.isFinite(value), what + " must not be negative");
        }

        private void require(boolean condition, String message) {
            if (!condition) {
                throw new IllegalArgumentException("body " + id + ": " + message);
            }
        }
    }
}
