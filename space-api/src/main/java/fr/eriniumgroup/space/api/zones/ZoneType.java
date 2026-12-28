package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.vessels.Vessel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * Une sorte de zone. Appelé depuis le fil du serveur ; une méthode qui lève est journalisée et ne fait pas tomber le
 * serveur.
 *
 * <p>Les occupants sont relevés toutes les {@code environment.sampleTicks} : entrées et sorties sont vues à ce rythme,
 * et {@code onTick} est appelé à chaque relevé pour chaque occupant.
 */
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

    /**
     * Un joueur vient d'entrer.
     *
     * @param zone   la zone
     * @param player le joueur
     */
    default void onEnter(Zone zone, ServerPlayer player) {
    }

    /**
     * Un véhicule vient d'entrer.
     *
     * @param zone   la zone
     * @param vessel le véhicule
     */
    default void onEnter(Zone zone, Vessel vessel) {
    }

    /**
     * Un joueur vient de sortir : il a bougé, il est mort, il s'est déconnecté, ou la zone a bougé ou disparu.
     *
     * @param zone   la zone, telle qu'il l'a connue
     * @param player le joueur
     */
    default void onLeave(Zone zone, ServerPlayer player) {
    }

    /**
     * Un véhicule vient de sortir : il a bougé ou été retiré, ou la zone a bougé ou disparu.
     *
     * @param zone   la zone, telle qu'il l'a connue
     * @param vessel le véhicule
     */
    default void onLeave(Zone zone, Vessel vessel) {
    }

    /**
     * Un joueur est dedans, à ce relevé.
     *
     * @param zone   la zone
     * @param player le joueur
     */
    default void onTick(Zone zone, ServerPlayer player) {
    }

    /**
     * Un véhicule est dedans, à ce relevé.
     *
     * @param zone   la zone
     * @param vessel le véhicule
     */
    default void onTick(Zone zone, Vessel vessel) {
    }
}
