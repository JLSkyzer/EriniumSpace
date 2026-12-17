package fr.eriniumgroup.space.api;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.nbt.CompoundTag;

/**
 * Un type dont les exemplaires gardent des données de mod sauvegardées. Quand le mod change la forme de ces données, il
 * augmente {@link #dataVersion()} et les convertit dans {@link #upgrade}.
 */
public interface DataType {

    /** {@return l'identifiant du type, écrit dans les sauvegardes : ne le changez plus après publication} */
    Id id();

    /** {@return la version actuelle de la forme des données} */
    default int dataVersion() {
        return 0;
    }

    /**
     * {@return les données converties à la version actuelle} Appelé au chargement pour des données d'une version plus
     * ancienne. Si la méthode lève, les données sont gardées telles quelles.
     *
     * @param data        les données lues
     * @param fromVersion la version sous laquelle elles ont été écrites
     */
    default CompoundTag upgrade(CompoundTag data, int fromVersion) {
        return data;
    }
}
