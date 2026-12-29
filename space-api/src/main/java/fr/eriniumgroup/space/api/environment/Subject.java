package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.api.zones.SubjectKind;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/**
 * Qui est exposé : un joueur, un véhicule, et les autres créatures qu'un mod ou un data pack désigne (étiquette
 * {@link EnvironmentTags#EXPOSED}, {@code RegisterSpaceEvent.exposedEntities}). Les autres n'ont ni dose ni exposition.
 *
 * @param kind   lequel
 * @param id     l'UUID de l'entité, ou l'identifiant du véhicule
 * @param player le joueur, vide pour le reste
 * @param entity la créature exposée, joueur compris ; vide pour un véhicule
 */
public record Subject(SubjectKind kind, UUID id, Optional<ServerPlayer> player, Optional<LivingEntity> entity) {

    /**
     * Refuse les valeurs nulles.
     *
     * @param kind   lequel
     * @param id     l'UUID de l'entité, ou l'identifiant du véhicule
     * @param player le joueur, vide pour le reste
     * @param entity la créature exposée
     */
    public Subject {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(entity, "entity");
    }

    /**
     * Un joueur ou un véhicule.
     *
     * @param kind   lequel
     * @param id     l'UUID du joueur, ou l'identifiant du véhicule
     * @param player le joueur, vide pour un véhicule
     */
    public Subject(SubjectKind kind, UUID id, Optional<ServerPlayer> player) {
        this(kind, id, player, player.map(found -> found));
    }
}
