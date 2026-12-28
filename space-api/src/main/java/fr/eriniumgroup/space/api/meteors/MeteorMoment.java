package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/**
 * Une météorite à un instant de son vol, et ce qui l'entoure.
 *
 * @param level       son monde
 * @param meteor      son identifiant
 * @param spec        sa description
 * @param position    où elle est, en blocs
 * @param velocity    sa vitesse, en m/s
 * @param mass        sa masse, en kg
 * @param environment les conditions à cet endroit ({@code EnvironmentService.at})
 * @param gravity     la pesanteur retenue, en m/s² : celle des conditions, sinon {@code meteors.unsaidGravity}
 * @param airDensity  la densité d'air retenue, en kg/m³ : la pression des conditions (sinon
 *                    {@code meteors.unsaidPressureKpa}) fois {@code meteors.densityPerKpa}
 * @param seconds     la durée du pas
 * @param age         les ticks déjà volés
 */
public record MeteorMoment(ServerLevel level, UUID meteor, MeteorSpec spec, Vec3d position, Vec3d velocity, double mass,
        Environment environment, double gravity, double airDensity, double seconds, long age) {
}
