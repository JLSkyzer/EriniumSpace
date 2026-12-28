package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Quelles faces de quels blocs retiennent l'air : portes, sas, matériaux d'un mod. Déclarée par
 * {@code RegisterSpaceEvent.airtightRule}.
 *
 * <p>Pour chaque face, la première règle déclarée dont {@link #applies} dit oui décide, par priorité croissante puis
 * identifiant ; si aucune, ou si elle lève (noté une fois dans le journal), la règle du moteur : une face pleine
 * ({@link #fullFace}). L'air passe d'un bloc à son voisin quand aucune des deux faces traversées ne le retient.
 *
 * <p>Appelée pour chaque face de chaque bloc d'un balayage, sur le fil du serveur : elle doit être courte et ne charger
 * aucun chunk. Le balayage n'interroge que des blocs chargés.
 */
public interface AirtightRule {

    /** {@return son identifiant} */
    Id id();

    /** {@return sa priorité, lue une fois} */
    default int priority() {
        return 0;
    }

    /**
     * {@return {@code true} si cette règle juge ce bloc} Par défaut, tous.
     *
     * @param level le monde
     * @param pos   le bloc
     * @param state son état
     */
    default boolean applies(ServerLevel level, BlockPos pos, BlockState state) {
        return true;
    }

    /**
     * {@return {@code true} si cette face du bloc retient l'air}
     *
     * @param level le monde
     * @param pos   le bloc
     * @param face  la face du bloc
     */
    boolean isAirtight(ServerLevel level, BlockPos pos, Direction face);

    /**
     * {@return la règle du moteur : la face est pleine} Une porte fermée retient l'air par la face qu'elle couvre, une
     * porte ouverte le laisse passer ; une dalle, par sa face pleine.
     *
     * @param level le monde
     * @param pos   le bloc
     * @param face  la face du bloc
     */
    static boolean fullFace(ServerLevel level, BlockPos pos, Direction face) {
        return level.getBlockState(pos).isFaceSturdy(level, pos, face);
    }
}
