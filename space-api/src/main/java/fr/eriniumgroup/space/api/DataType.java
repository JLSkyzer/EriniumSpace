package fr.eriniumgroup.space.api;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.nbt.CompoundTag;

/**
 * Un type dont les exemplaires gardent des données de mod sauvegardées. Quand le mod change la forme de ces données, il
 * augmente {@link #dataVersion()} et les convertit dans {@link #upgrade}.
 *
 * <p><strong>Une donnée n'est jamais réécrite sous une autre version que la sienne.</strong> Celle que la conversion n'a
 * pas su faire, comme celle écrite par une version plus récente que le mod chargé (retour à une ancienne version), est
 * gardée telle quelle avec son numéro ; le moteur la recopie ainsi quand il sauvegarde le reste, et refuse de la
 * remplacer ({@link SpaceRefusedException#NEWER_DATA}).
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
     * ancienne seulement. Si la méthode lève, les données sont gardées telles quelles, à leur version.
     *
     * @param data        les données lues
     * @param fromVersion la version sous laquelle elles ont été écrites
     */
    default CompoundTag upgrade(CompoundTag data, int fromVersion) {
        return data;
    }
}
