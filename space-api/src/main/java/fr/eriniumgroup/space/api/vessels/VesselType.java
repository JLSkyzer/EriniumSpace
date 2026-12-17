package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.ownership.Actions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Une sorte de véhicule : navette, cargo, sonde, station mobile. Appelé depuis le fil du serveur.
 */
public interface VesselType extends DataType {

    /** {@return comment ses trajets se calculent} */
    TrajectoryPlanner planner();

    /**
     * {@return {@code true} si ce joueur peut le commander} Par défaut : le droit {@link Actions#PILOT} auprès de son
     * propriétaire ; sans propriétaire, les opérateurs.
     *
     * @param player le joueur
     * @param vessel le véhicule
     */
    default boolean mayCommand(ServerPlayer player, Vessel vessel) {
        return vessel.owner()
                .map(owner -> SpaceApi.require(player.server).ownership().may(owner, player.getUUID(), Actions.PILOT))
                .orElseGet(() -> player.hasPermissions(2));
    }

    /**
     * {@return {@code true} si ce joueur doit connaître ce véhicule} Ce qui n'est pas visible n'est pas envoyé à son
     * client.
     *
     * @param player le joueur
     * @param vessel le véhicule
     */
    default boolean visibleTo(ServerPlayer player, Vessel vessel) {
        return true;
    }

    /**
     * {@return ce que le client de ce joueur reçoit avec le véhicule} Vide par défaut : {@link Vessel#data()} n'est
     * jamais envoyé tel quel.
     *
     * @param player le joueur
     * @param vessel le véhicule
     */
    default CompoundTag clientData(ServerPlayer player, Vessel vessel) {
        return new CompoundTag();
    }

    /**
     * {@return le nombre de places à bord ; sans limite par défaut}
     *
     * @param vessel le véhicule
     */
    default int crewCapacity(Vessel vessel) {
        return Integer.MAX_VALUE;
    }

    /**
     * Appelé quand un trajet se termine, joueur présent ou non.
     *
     * @param server le serveur
     * @param vessel le véhicule, à l'arrêt à sa destination
     */
    default void arrived(MinecraftServer server, Vessel vessel) {
    }
}
