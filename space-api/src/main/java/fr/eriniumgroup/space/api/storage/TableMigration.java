package fr.eriniumgroup.space.api.storage;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.nbt.CompoundTag;

/** Convertit les valeurs d'une table écrites par une version plus ancienne du mod. */
public interface TableMigration {

    /** {@return la table} */
    Id table();

    /** {@return la version actuelle de ses valeurs} */
    int version();

    /**
     * {@return la valeur convertie à la version actuelle} Appliqué une fois par valeur. Si la méthode lève, la valeur
     * est gardée telle quelle.
     *
     * @param key         la clé
     * @param value       la valeur lue
     * @param fromVersion la version sous laquelle elle a été écrite
     */
    CompoundTag upgrade(String key, CompoundTag value, int fromVersion);
}
