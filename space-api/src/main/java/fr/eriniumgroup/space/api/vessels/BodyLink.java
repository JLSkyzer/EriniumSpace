package fr.eriniumgroup.space.api.vessels;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;

/**
 * Ce qui tient à une prise d'un corps : un autre véhicule, un corps qui n'est d'aucun véhicule (charge au bout d'un
 * treuil, caisse) ou un bloc du monde (ancrage). Des informations pourront s'y ajouter, toujours avec une valeur par
 * défaut.
 */
public interface BodyLink {

    /** {@return la prise de ce corps} */
    String socket();

    /** {@return l'autre véhicule, vide si ce qui tient n'en est pas un} */
    default Optional<UUID> otherVessel() {
        return Optional.empty();
    }

    /** {@return ce par quoi l'autre corps se reconnaît ({@link VesselBody#key}), vide pour un ancrage} */
    default Optional<UUID> otherBody() {
        return Optional.empty();
    }

    /** {@return la prise de l'autre, vide s'il n'en a pas} */
    default String otherSocket() {
        return "";
    }

    /** {@return le bloc où la prise est ancrée, vide si elle tient un corps} */
    default Optional<BlockPos> anchor() {
        return Optional.empty();
    }

    /**
     * {@return le début d'une description de ce qui tient à une prise}
     *
     * @param socket la prise de ce corps
     */
    static Builder builder(String socket) {
        return new Builder(socket);
    }

    /** Décrit un {@link BodyLink}, pour un corps fourni par un mod. */
    final class Builder {
        private final String socket;
        private UUID otherVessel;
        private UUID otherBody;
        private String otherSocket = "";
        private BlockPos anchor;

        private Builder(String socket) {
            this.socket = Objects.requireNonNull(socket, "socket");
        }

        /**
         * {@return ce constructeur}
         *
         * @param vessel l'autre véhicule, {@code null} pour aucun
         */
        public Builder otherVessel(@Nullable UUID vessel) {
            otherVessel = vessel;
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param key ce par quoi l'autre corps se reconnaît, {@code null} pour aucun
         */
        public Builder otherBody(@Nullable UUID key) {
            otherBody = key;
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param name la prise de l'autre
         */
        public Builder otherSocket(String name) {
            otherSocket = Objects.requireNonNull(name, "name");
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param block le bloc d'ancrage, {@code null} pour aucun
         */
        public Builder anchor(@Nullable BlockPos block) {
            anchor = block == null ? null : block.immutable();
            return this;
        }

        /** {@return la description} */
        public BodyLink build() {
            record Plain(String socket, Optional<UUID> otherVessel, Optional<UUID> otherBody, String otherSocket,
                    Optional<BlockPos> anchor) implements BodyLink {
            }
            return new Plain(socket, Optional.ofNullable(otherVessel), Optional.ofNullable(otherBody), otherSocket,
                    Optional.ofNullable(anchor));
        }
    }
}
