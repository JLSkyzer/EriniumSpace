package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.core.blueprint.Blueprint;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.BlockPos;

/**
 * Un cratère à poser : un plan, et la place de son coin minimal.
 *
 * @param plan    le plan ; son air creuse, son vide laisse
 * @param origin  le bloc où tombe la place {@code (0, 0, 0)} du plan
 * @param ignores les protections auxquelles ce cratère passe outre ; aucune pour le cratère du moteur
 */
public record MeteorCrater(Blueprint plan, BlockPos origin, Set<MeteorCrater.Protection> ignores) {

    /** Ce que le moteur retire d'un cratère, sauf à qui passe outre. */
    public enum Protection {
        /** Les places et les entités qu'une région ne laisse pas exploser. */
        REGIONS,
        /** Les blocs incassables. */
        UNBREAKABLE,
        /** Les blocs à données (coffres) ; {@code meteors.destroyBlockEntities} les ouvre à tous les cratères. */
        BLOCK_ENTITIES
    }

    /**
     * Vérifie et copie.
     *
     * @param plan    le plan
     * @param origin  la place
     * @param ignores les protections passées outre
     */
    public MeteorCrater {
        Objects.requireNonNull(plan, "plan");
        origin = Objects.requireNonNull(origin, "origin").immutable();
        ignores = Set.copyOf(ignores);
    }

    /**
     * Un cratère que toute protection retient.
     *
     * @param plan   le plan
     * @param origin la place
     */
    public MeteorCrater(Blueprint plan, BlockPos origin) {
        this(plan, origin, Set.of());
    }
}
