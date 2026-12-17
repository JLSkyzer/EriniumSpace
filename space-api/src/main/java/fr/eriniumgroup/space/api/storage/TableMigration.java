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
     * {@return la valeur convertie à la version actuelle} Appliqué une fois par valeur d'une version plus ancienne. Si la
     * méthode lève, la valeur est gardée telle quelle, à sa version. Une valeur d'une version plus récente que
     * {@link #version()}, ou dont la conversion a levé, n'est pas réécrite : la lire, l'écrire ou la retirer lève
     * {@code SpaceRefusedException} ({@code NEWER_DATA}).
     *
     * @param key         la clé
     * @param value       la valeur lue
     * @param fromVersion la version sous laquelle elle a été écrite
     */
    CompoundTag upgrade(String key, CompoundTag value, int fromVersion);
}
