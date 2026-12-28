package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.api.zones.SubjectKind;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/**
 * Qui est exposé : un joueur ou un véhicule. Les autres créatures n'ont ni dose ni exposition ; un mod qui en veut lit
 * {@link EnvironmentService} à leur place.
 *
 * @param kind   lequel des deux
 * @param id     l'UUID du joueur, ou l'identifiant du véhicule
 * @param player le joueur, vide pour un véhicule
 */
public record Subject(SubjectKind kind, UUID id, Optional<ServerPlayer> player) {

    /**
     * Refuse les valeurs nulles.
     *
     * @param kind   lequel des deux
     * @param id     l'UUID du joueur, ou l'identifiant du véhicule
     * @param player le joueur, vide pour un véhicule
     */
    public Subject {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(player, "player");
    }
}
