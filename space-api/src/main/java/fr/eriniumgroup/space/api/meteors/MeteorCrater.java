package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.core.blueprint.Blueprint;
import java.util.Objects;
import net.minecraft.core.BlockPos;

/**
 * Un cratère à poser : un plan, et la place de son coin minimal.
 *
 * @param plan   le plan ; son air creuse, son vide laisse
 * @param origin le bloc où tombe la place {@code (0, 0, 0)} du plan
 */
public record MeteorCrater(Blueprint plan, BlockPos origin) {

    /**
     * Vérifie.
     *
     * @param plan   le plan
     * @param origin la place
     */
    public MeteorCrater {
        Objects.requireNonNull(plan, "plan");
        origin = Objects.requireNonNull(origin, "origin").immutable();
    }
}
