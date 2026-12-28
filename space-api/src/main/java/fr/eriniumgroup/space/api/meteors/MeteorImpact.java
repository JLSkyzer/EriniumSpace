package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Un choc au sol.
 *
 * @param level    le monde
 * @param meteor   la météorite
 * @param block    le bloc touché
 * @param point    le point exact du choc
 * @param velocity la vitesse au choc, en m/s
 * @param mass     la masse au choc, en kg
 * @param energy   l'énergie du choc, en joules
 * @param hardness la dureté du bloc touché ; très grande pour un bloc incassable
 */
public record MeteorImpact(ServerLevel level, Meteor meteor, BlockPos block, Vec3d point, Vec3d velocity, double mass,
        double energy, double hardness) {
}
