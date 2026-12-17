package fr.eriniumgroup.space.api.scheduling;

import fr.eriniumgroup.space.core.Id;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Programme des tâches à l'heure de l'univers. */
public interface Scheduler {

    /**
     * {@return l'identifiant de la programmation}
     *
     * @param task la tâche
     * @param time l'heure d'univers
     * @param data ses données, copiées
     */
    UUID at(Id task, double time, CompoundTag data);

    /**
     * {@return l'identifiant de la programmation}
     *
     * @param task     la tâche
     * @param interval le temps entre deux exécutions, en secondes d'univers
     * @param data     ses données, copiées
     */
    UUID every(Id task, double interval, CompoundTag data);

    /**
     * {@return {@code true} si une programmation a été retirée}
     *
     * @param id la programmation
     */
    boolean cancel(UUID id);
}
