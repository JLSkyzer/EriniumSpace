package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.api.DataType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * Des données qu'un mod attache à des véhicules, les siens ou ceux d'un autre : un moteur ajouté, une assurance, une
 * cargaison. Chaque attache a son identifiant et sa version ; l'écrire ne touche ni aux données du type du véhicule, ni
 * aux attaches des autres. S'enregistre par {@code RegisterSpaceEvent.vesselAttachment}.
 */
public interface VesselAttachmentType extends DataType {

    /**
     * {@return ce que le client de ce joueur reçoit de cette attache} Rien par défaut : une étiquette vide n'est pas
     * envoyée.
     *
     * @param player le joueur
     * @param vessel le véhicule
     * @param data   les données de l'attache
     */
    default CompoundTag clientData(ServerPlayer player, Vessel vessel, CompoundTag data) {
        return new CompoundTag();
    }
}
