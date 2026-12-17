package fr.eriniumgroup.space.api.transit;

import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * D'où chaque joueur regarde l'espace : ce qui décide du ciel qu'il voit. Par défaut le moteur le déduit de l'endroit
 * où il est (astre, région ancrée, véhicule).
 */
public interface ViewpointService {

    /**
     * Fixe le point de vue d'un joueur, jusqu'à {@link #clear}.
     *
     * @param player le joueur
     * @param pose   d'où il regarde
     */
    void set(ServerPlayer player, Pose pose);

    /**
     * Fait suivre au point de vue d'un joueur une chose, jusqu'à {@link #clear}.
     *
     * @param player le joueur
     * @param ref    ce qu'il suit
     */
    void follow(ServerPlayer player, Ref ref);

    /**
     * Place le point de vue d'un joueur sur un mouvement autour d'une chose, une orbite par exemple, jusqu'à
     * {@link #clear}.
     *
     * @param player le joueur
     * @param anchor la place suivie
     */
    void follow(ServerPlayer player, Anchor anchor);

    /**
     * Rend au moteur le choix du point de vue.
     *
     * @param player le joueur
     */
    void clear(ServerPlayer player);

    /**
     * {@return la place dans l'espace d'un endroit d'un monde, vide s'il n'en a pas}
     *
     * @param level le monde
     * @param pos   l'endroit
     */
    Optional<Pose> positionOf(ServerLevel level, BlockPos pos);

    /**
     * {@return d'où ce joueur regardait la dernière fois qu'on l'a su, présent ou non}
     *
     * @param player son UUID
     */
    Optional<Pose> lastPositionOf(UUID player);
}
