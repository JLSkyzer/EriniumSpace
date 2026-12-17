package fr.eriniumgroup.space.api.scheduling;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;

/** Ce qu'une tâche programmée exécute. Seuls son identifiant et ses données sont sauvegardés. */
public interface ScheduledTask {

    /** {@return son identifiant} */
    Id id();

    /**
     * Exécute la tâche, sur le fil du serveur.
     *
     * @param server le serveur
     * @param data   les données données à la programmation
     * @param missed le nombre d'échéances passées sans exécution depuis la précédente
     */
    void run(MinecraftServer server, CompoundTag data, int missed);
}
