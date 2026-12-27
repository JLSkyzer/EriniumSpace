package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Une surface posable d'un astre : un pavé d'une dimension. Un astre peut en avoir plusieurs (surface, sous-sol,
 * couches), et plusieurs astres peuvent se partager une dimension par des pavés disjoints. Immuable.
 *
 * <p>Au-dessus de {@link #exitY} on repart dans l'espace ; on arrive à {@link #entryY}, toujours plus bas. Le moteur
 * n'ajuste jamais une arrivée au terrain.
 */
public interface Surface {
    /** L'identifiant de l'unique surface d'un astre qui n'en nomme pas. */
    Id MAIN = new Id("eriniumspace", "surface");

    /** {@return son identifiant, unique dans l'astre} */
    Id id();

    /** {@return la dimension, au sens de Minecraft} */
    Id dimension();

    /** {@return le pavé de la dimension qui appartient à l'astre} */
    Box box();

    /** {@return le x d'arrivée par défaut} */
    int arrivalX();

    /** {@return le z d'arrivée par défaut} */
    int arrivalZ();

    /** {@return l'altitude à laquelle on arrive} */
    int entryY();

    /** {@return l'altitude au-dessus de laquelle on repart} */
    int exitY();

    /**
     * {@return le monde de data pack dont le moteur copie le type de dimension et le générateur quand il crée le monde de
     * cette surface, la première fois qu'on en a besoin ; vide si la surface est un monde qui existe déjà}
     */
    default Optional<Id> template() {
        return Optional.empty();
    }

    /**
     * {@return la graine du terrain de cette surface ; vide : elle est dérivée de celle de l'univers, de l'astre et de
     * la surface}
     */
    default OptionalLong seed() {
        return OptionalLong.empty();
    }

    /** {@return l'horloge du monde de cette surface (le jour de l'astre) ; vide : l'heure de Minecraft} */
    default Optional<LawRef> clock() {
        return Optional.empty();
    }

    /** {@return la météo du monde de cette surface ; vide : celle de Minecraft} */
    default Optional<LawRef> weather() {
        return Optional.empty();
    }

    /**
     * {@return le fournisseur de surface qui fabrique le monde (à la place du modèle) ; vide : le modèle, ou aucun si la
     * surface n'a pas de {@link #template()}}
     */
    default Optional<Id> provider() {
        return Optional.empty();
    }

    /** {@return vrai si le moteur ne décharge jamais le monde de cette surface au repos} */
    default boolean keepLoaded() {
        return false;
    }

    /**
     * {@return un builder pour une nouvelle surface}
     *
     * @param id        son identifiant dans l'astre
     * @param dimension la dimension
     */
    static Builder builder(Id id, Id dimension) {
        return new Builder(id, dimension);
    }

    /** {@return un builder rempli avec cette surface} */
    default Builder toBuilder() {
        Builder builder = builder(id(), dimension()).box(box()).arrival(arrivalX(), arrivalZ())
                .heights(entryY(), exitY()).keepLoaded(keepLoaded());
        template().ifPresent(builder::template);
        seed().ifPresent(builder::seed);
        clock().ifPresent(builder::clock);
        weather().ifPresent(builder::weather);
        provider().ifPresent(builder::provider);
        return builder;
    }

    /** Construit une {@link Surface}. Non partageable entre fils. */
    final class Builder {
        private final Id id;
        private final Id dimension;
        private Box box = Box.WORLD;
        private Integer arrivalX;
        private Integer arrivalZ;
        private Integer entryY;
        private Integer exitY;
        private Id template;
        private Long seed;
        private LawRef clock;
        private LawRef weather;
        private Id provider;
        private boolean keepLoaded;

        private Builder(Id id, Id dimension) {
            this.id = Objects.requireNonNull(id, "id");
            this.dimension = Objects.requireNonNull(dimension, "dimension");
        }

        /**
         * {@return ce builder}
         *
         * @param value le pavé ; par défaut toute la dimension
         */
        public Builder box(Box value) {
            box = Objects.requireNonNull(value, "box");
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param x le x d'arrivée ; par défaut le milieu du pavé
         * @param z le z d'arrivée ; par défaut le milieu du pavé
         */
        public Builder arrival(int x, int z) {
            arrivalX = x;
            arrivalZ = z;
            return this;
        }

        /**
         * {@return ce builder} Obligatoire.
         *
         * @param entry l'altitude d'arrivée
         * @param exit  l'altitude de départ, strictement au-dessus
         */
        public Builder heights(int entry, int exit) {
            entryY = entry;
            exitY = exit;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value le monde de data pack dont on copie le type et le générateur quand le monde de la surface est créé
         */
        public Builder template(Id value) {
            template = Objects.requireNonNull(value, "template");
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la graine du terrain de la surface ; par défaut dérivée de celle de l'univers
         */
        public Builder seed(long value) {
            seed = value;
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value l'horloge du monde de la surface
         */
        public Builder clock(LawRef value) {
            clock = Objects.requireNonNull(value, "clock");
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value la météo du monde de la surface
         */
        public Builder weather(LawRef value) {
            weather = Objects.requireNonNull(value, "weather");
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value le fournisseur de surface déclaré par un mod, à la place du modèle
         */
        public Builder provider(Id value) {
            provider = Objects.requireNonNull(value, "provider");
            return this;
        }

        /**
         * {@return ce builder}
         *
         * @param value vrai pour que le moteur ne décharge jamais le monde de la surface au repos ; par défaut faux
         */
        public Builder keepLoaded(boolean value) {
            keepLoaded = value;
            return this;
        }

        /**
         * {@return la surface}
         *
         * @throws IllegalStateException    si les altitudes n'ont pas été données
         * @throws IllegalArgumentException si {@code entryY >= exitY}, ou si l'arrivée est hors du pavé
         */
        public Surface build() {
            if (entryY == null) {
                throw new IllegalStateException("surface " + id + " needs its entry and exit heights");
            }
            if (entryY >= exitY) {
                throw new IllegalArgumentException("surface " + id + ": entryY " + entryY + " must be below exitY "
                        + exitY);
            }
            int x = arrivalX != null ? arrivalX : (int) (((long) box.minX() + box.maxX()) / 2);
            int z = arrivalZ != null ? arrivalZ : (int) (((long) box.minZ() + box.maxZ()) / 2);
            if (x < box.minX() || x > box.maxX() || z < box.minZ() || z > box.maxZ()) {
                throw new IllegalArgumentException("surface " + id + ": the arrival point is outside its box");
            }
            return new BuiltSurface(id, dimension, box, x, z, entryY, exitY, Optional.ofNullable(template),
                    seed == null ? OptionalLong.empty() : OptionalLong.of(seed), Optional.ofNullable(clock),
                    Optional.ofNullable(weather), Optional.ofNullable(provider), keepLoaded);
        }
    }
}
