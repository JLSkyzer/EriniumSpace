package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.core.Id;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Une sorte de véhicule : navette, cargo, sonde, station mobile. Appelé depuis le fil du serveur.
 *
 * <p>Un opérateur ({@code OwnershipService.isOperator}) passe toujours : le moteur ne demande pas au type s'il peut
 * commander ou embarquer.
 *
 * <p>Un siège refusé dit au joueur l'une de ces clés de traduction, que le mod traduit :
 * {@code eriniumspace.seat.aboard_elsewhere}, {@code .full}, {@code .not_allowed}, {@code .cancelled},
 * {@code .in_flight}.
 */
public interface VesselType extends DataType {

    /**
     * {@return l'identifiant du planificateur de ses trajets} Celui du moteur par défaut.
     *
     * @param vessel le véhicule
     */
    default Id planner(Vessel vessel) {
        return TrajectoryPlanner.DIRECT;
    }

    /**
     * {@return {@code true} si ce joueur peut le commander} Par défaut : le droit {@link Actions#PILOT} auprès de son
     * propriétaire ; sans propriétaire, les opérateurs seuls.
     *
     * @param player le joueur
     * @param vessel le véhicule
     */
    default boolean mayCommand(ServerPlayer player, Vessel vessel) {
        return SpaceApi.require(player.server).ownership().allows(player, vessel.owner(), Actions.PILOT);
    }

    /**
     * {@return {@code true} si ce joueur peut monter à bord à ce poste} Par défaut : le droit {@link Actions#BOARD}
     * auprès de son propriétaire ; sans propriétaire, les opérateurs seuls. N'est demandé que par
     * {@code VesselService.mayBoard} : {@code VesselService.board} ne vérifie rien.
     *
     * @param player le joueur
     * @param vessel le véhicule
     * @param role   le poste
     */
    default boolean mayBoard(ServerPlayer player, Vessel vessel, Id role) {
        return SpaceApi.require(player.server).ownership().allows(player, vessel.owner(), Actions.BOARD);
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
     * {@return la definition d'AxionEngine du corps de ce véhicule ; vide par défaut : le moteur ne lui en fait pas}
     * Le modèle et la definition viennent du mod, qui les enregistre auprès d'AxionEngine.
     *
     * @param vessel le véhicule
     */
    default Optional<Id> definition(Vessel vessel) {
        return Optional.empty();
    }

    /**
     * {@return le poste de qui s'assoit à ce siège} Par défaut {@code eriniumspace:<siège>}.
     *
     * @param vessel le véhicule
     * @param seat   le nom du siège dans le corps
     */
    default Id role(Vessel vessel, String seat) {
        return new Id("eriniumspace", seat.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_"));
    }

    /**
     * {@return {@code true} si ce joueur peut quitter son siège de lui-même} Par défaut : pas en vol, le moteur ne
     * sachant pas y faire marcher ou flotter quelqu'un.
     *
     * @param player   le joueur
     * @param vessel   le véhicule
     * @param inFlight si le véhicule vole dans l'espace
     */
    default boolean mayLeaveSeat(ServerPlayer player, Vessel vessel, boolean inFlight) {
        return !inFlight;
    }

    /**
     * Appelé quand le corps d'un véhicule est détruit : le véhicule reste, épave.
     *
     * @param server le serveur
     * @param vessel le véhicule
     */
    default void bodyLost(MinecraftServer server, Vessel vessel) {
    }

    /**
     * Appelé quand un trajet se termine, joueur présent ou non.
     *
     * @param server le serveur
     * @param vessel le véhicule, à l'arrêt à sa destination, ou dans le monde si elle est une surface
     */
    default void arrived(MinecraftServer server, Vessel vessel) {
    }
}
