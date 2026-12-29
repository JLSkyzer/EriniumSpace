package fr.eriniumgroup.space.server;

import net.minecraft.server.level.ServerLevel;

/** Une section de chunk qui sait où elle est, pour {@link BlockGuard}. Ajouté aux sections par un mixin. */
public interface GuardedSection {
    void eriniumspace$follow(ServerLevel level, int minX, int minY, int minZ);
}
