package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.coordinates.Pose;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Les conditions en un point. Forme déclarée ; fournie à partir du lot 4. */
public interface EnvironmentService {

    /**
     * {@return les conditions en ce bloc}
     *
     * @param level le monde
     * @param pos   le bloc
     */
    Environment at(ServerLevel level, BlockPos pos);

    /**
     * {@return les conditions en ce point de l'espace}
     *
     * @param pose le point
     */
    Environment at(Pose pose);
}
