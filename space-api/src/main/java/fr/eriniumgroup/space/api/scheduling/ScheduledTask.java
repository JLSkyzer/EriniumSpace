package fr.eriniumgroup.space.api.scheduling;

import fr.eriniumgroup.space.api.DataType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;

/**
 * Ce qu'une tâche programmée exécute. Seuls son identifiant, ses données et leur version sont sauvegardés :
 * {@link #dataVersion()} et {@link #upgrade} convertissent celles d'une version plus ancienne avant {@link #run}. Une
 * programmation dont la tâche manque, ou dont les données sont plus récentes, attend sans s'exécuter.
 */
public interface ScheduledTask extends DataType {

    /**
     * Exécute la tâche, sur le fil du serveur.
     *
     * @param server le serveur
     * @param data   les données données à la programmation
     * @param missed le nombre d'échéances passées sans exécution depuis la précédente
     */
    void run(MinecraftServer server, CompoundTag data, int missed);
}
