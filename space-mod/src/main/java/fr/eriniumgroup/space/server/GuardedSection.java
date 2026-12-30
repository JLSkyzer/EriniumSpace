package fr.eriniumgroup.space.server;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Une section de chunk qui sait où elle est, pour {@link BlockGuard}. Ajouté aux sections par un mixin. */
public interface GuardedSection {
    void eriniumspace$follow(ServerLevel level, int minX, int minY, int minZ);

    /**
     * Juge une écriture faite dans la palette de la section.
     *
     * @return faux pour la refuser
     */
    boolean eriniumspace$judge(int x, int y, int z, BlockState before, BlockState after);
}
