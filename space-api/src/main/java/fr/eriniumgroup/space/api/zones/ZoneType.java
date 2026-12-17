package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.api.DataType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** Une sorte de zone. Appelé depuis le fil du serveur. */
public interface ZoneType extends DataType {

    /**
     * {@return {@code true} si ce joueur doit connaître cette zone}
     *
     * @param player le joueur
     * @param zone   la zone
     */
    default boolean visibleTo(ServerPlayer player, Zone zone) {
        return true;
    }

    /**
     * {@return ce que le client de ce joueur reçoit avec la zone}
     *
     * @param player le joueur
     * @param zone   la zone
     */
    default CompoundTag clientData(ServerPlayer player, Zone zone) {
        return new CompoundTag();
    }
}
