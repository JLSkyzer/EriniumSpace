package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.nbt.CompoundTag;

/**
 * Ce qu'est une météorite à son lancement. Immuable. Se construit par {@link #builder} : de nouveaux champs peuvent
 * arriver.
 *
 * @param kind       sa sorte, au choix du mod : le moteur ne la lit pas, les clients et les écouteurs la reçoivent
 * @param entry      son point de départ, en blocs
 * @param velocity   sa vitesse de départ, en mètres par seconde
 * @param mass       sa masse, en kg
 * @param radius     son rayon, en mètres, pour la traînée de l'air
 * @param resources  ce qu'elle laisse
 * @param block      l'état du bloc qu'on en voit ; vide : rien n'est affiché par le moteur
 * @param particle   la particule de sa traînée, dans l'écriture de {@code /particle} ({@code minecraft:flame},
 *                   {@code minecraft:dust 1 0.5 0 2}) ; vide : aucune
 * @param particles  combien par tick
 * @param trajectory la loi de son vol
 * @param crater     la loi de son cratère
 * @param seed       sa graine
 * @param data       des données du mod, <b>envoyées aux clients</b> avec l'annonce, pour son propre dessin ; les lois les
 *                   lisent aussi
 * @param announced  si les clients de son monde en sont prévenus ({@code meteors.announce})
 * @param unloadedChunks ce qu'elle fait devant un chunk non chargé ; vide : {@code meteors.unloadedChunks}
 */
public record MeteorSpec(Id kind, Vec3d entry, Vec3d velocity, double mass, double radius, ResourceSpec resources,
        Optional<String> block, Optional<String> particle, int particles, Id trajectory, Id crater, long seed,
        CompoundTag data, boolean announced, Optional<MeteorSpec.UnloadedChunks> unloadedChunks) {
    /** Ce qu'une météorite fait quand son chemin arrive dans un chunk non chargé. */
    public enum UnloadedChunks {
        /** Elle est perdue ({@link Meteor.State#ABANDONED}). */
        ABANDON,
        /** Elle s'arrête devant lui et reprend quand il est chargé ; son temps de vol continue de compter. */
        WAIT,
        /**
         * Elle le charge (et ses voisins) le temps de passer ou de poser son cratère, sans le garder chargé ; elle peut
         * aussi partir d'un chunk non chargé.
         */
        LOAD
    }

    /** Le vol du moteur : pesanteur, traînée et ablation selon l'environnement. */
    public static final Id BALLISTIC = new Id("eriniumspace", "ballistic");
    /** Le cratère du moteur : un bol à la mesure de l'énergie, ses éjectas, et les ressources au fond. */
    public static final Id BOWL = new Id("eriniumspace", "crater");
    /** Aucun cratère. */
    public static final Id NO_CRATER = new Id("eriniumspace", "no_crater");
    /** La plus grande taille des données d'un mod, en octets. */
    public static final int MAX_DATA_BYTES = 32 * 1024;

    /**
     * Vérifie et copie.
     *
     * @param kind       la sorte
     * @param entry      le départ
     * @param velocity   la vitesse
     * @param mass       la masse, positive
     * @param radius     le rayon, positif
     * @param resources  les ressources
     * @param block      le bloc affiché
     * @param particle   la particule
     * @param particles  leur nombre par tick, de 0 à 1000
     * @param trajectory la loi de vol
     * @param crater     la loi de cratère
     * @param seed       la graine
     * @param data       les données
     * @param announced  annoncée aux clients
     * @param unloadedChunks devant un chunk non chargé
     * @throws IllegalArgumentException si une valeur ne convient pas
     */
    public MeteorSpec {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(velocity, "velocity");
        Objects.requireNonNull(resources, "resources");
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(particle, "particle");
        Objects.requireNonNull(trajectory, "trajectory");
        Objects.requireNonNull(crater, "crater");
        Objects.requireNonNull(unloadedChunks, "unloadedChunks");
        data = Objects.requireNonNull(data, "data").copy();
        if (!entry.isFinite() || !velocity.isFinite()) {
            throw new IllegalArgumentException("a meteor needs a finite entry and velocity: " + entry + ", " + velocity);
        }
        if (!(mass > 0) || mass > Double.MAX_VALUE || !(radius > 0) || radius > 1000) {
            throw new IllegalArgumentException("a meteor needs a positive mass and a radius of at most 1000: mass "
                    + mass + ", radius " + radius);
        }
        if (particles < 0 || particles > 1000) {
            throw new IllegalArgumentException("from 0 to 1000 particles per tick, got " + particles);
        }
    }

    /** {@return une copie des données} */
    @Override
    public CompoundTag data() {
        return data.copy();
    }

    /**
     * {@return un constructeur} Sans autre appel : aucun bloc ni particule, aucune ressource, le vol et le cratère du
     * moteur, une graine au hasard, annoncée.
     *
     * @param kind     la sorte
     * @param entry    le départ, en blocs
     * @param velocity la vitesse, en m/s
     * @param mass     la masse, en kg
     * @param radius   le rayon, en mètres
     */
    public static Builder builder(Id kind, Vec3d entry, Vec3d velocity, double mass, double radius) {
        return new Builder(kind, entry, velocity, mass, radius);
    }

    /** Construit une {@link MeteorSpec}. */
    public static final class Builder {
        private final Id kind;
        private final Vec3d entry;
        private final Vec3d velocity;
        private final double mass;
        private final double radius;
        private final List<ResourceSpec.Entry> resources = new ArrayList<>();
        private String block;
        private String particle;
        private int particles;
        private Id trajectory = BALLISTIC;
        private Id crater = BOWL;
        private long seed = ThreadLocalRandom.current().nextLong();
        private CompoundTag data = new CompoundTag();
        private boolean announced = true;
        private UnloadedChunks unloadedChunks;

        private Builder(Id kind, Vec3d entry, Vec3d velocity, double mass, double radius) {
            this.kind = kind;
            this.entry = entry;
            this.velocity = velocity;
            this.mass = mass;
            this.radius = radius;
        }

        /**
         * {@return ce constructeur}
         *
         * @param state l'état d'un bloc, dans l'écriture des commandes
         * @param count combien
         */
        public Builder resource(String state, int count) {
            resources.add(new ResourceSpec.Entry(state, count));
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param state l'état du bloc affiché
         */
        public Builder block(String state) {
            this.block = state;
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param text    la particule, dans l'écriture de {@code /particle}
         * @param perTick combien par tick
         */
        public Builder particle(String text, int perTick) {
            this.particle = text;
            this.particles = perTick;
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param law la loi de vol
         */
        public Builder trajectory(Id law) {
            this.trajectory = law;
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param law la loi de cratère ; {@link MeteorSpec#NO_CRATER} pour aucun
         */
        public Builder crater(Id law) {
            this.crater = law;
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param value la graine
         */
        public Builder seed(long value) {
            this.seed = value;
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param value les données du mod, envoyées aux clients
         */
        public Builder data(CompoundTag value) {
            this.data = value;
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param value si les clients en sont prévenus
         */
        public Builder announced(boolean value) {
            this.announced = value;
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param value ce qu'elle fait devant un chunk non chargé, au lieu de {@code meteors.unloadedChunks}
         */
        public Builder unloadedChunks(UnloadedChunks value) {
            this.unloadedChunks = value;
            return this;
        }

        /** {@return la description} */
        public MeteorSpec build() {
            return new MeteorSpec(kind, entry, velocity, mass, radius, new ResourceSpec(resources),
                    Optional.ofNullable(block), Optional.ofNullable(particle), particles, trajectory, crater, seed, data,
                    announced, Optional.ofNullable(unloadedChunks));
        }
    }
}
