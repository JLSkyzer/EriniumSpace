package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Modifie les conditions : base pressurisée, champ de gravité, nuage radioactif. Les fournisseurs s'appliquent l'un
 * après l'autre, par priorité croissante, le dernier ayant le dernier mot.
 */
public interface EnvironmentProvider {

    /** {@return son identifiant} */
    Id id();

    /** {@return sa priorité} */
    default int priority() {
        return 0;
    }

    /**
     * {@return les conditions en ce bloc ; {@code current} s'il n'a rien à y changer}
     *
     * @param level   le monde
     * @param pos     le bloc
     * @param current ce que disent les précédents
     */
    Environment apply(ServerLevel level, BlockPos pos, Environment current);

    /**
     * {@return les conditions en ce point de l'espace}
     *
     * @param pose    le point
     * @param current ce que disent les précédents
     */
    default Environment apply(Pose pose, Environment current) {
        return current;
    }
}
