package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Une sorte de véhicule : navette, cargo, sonde, station mobile. Appelé depuis le fil du serveur.
 *
 * <p>Un opérateur ({@code OwnershipService.isOperator}) passe sans que le moteur demande au type s'il peut commander,
 * voyager ou embarquer, tant que le réglage {@code permissions.operator_bypass} est vrai et que le type l'accepte
 * ({@link #operatorsBypass}). Les règles par défaut ne regardent donc que les droits du propriétaire
 * ({@code OwnershipService.may}).
 *
 * <p>Un siège refusé dit au joueur l'une de ces clés de traduction, que le mod traduit :
 * {@code eriniumspace.seat.aboard_elsewhere}, {@code .full}, {@code .not_allowed}, {@code .cancelled},
 * {@code .in_flight}.
 *
 * <p>Les méthodes ajoutées après la publication arrivent avec une implémentation par défaut.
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
        return vessel.owner().map(owner -> SpaceApi.require(player.server).ownership()
                .may(owner, player.getUUID(), Actions.PILOT)).orElse(false);
    }

    /**
     * {@return {@code true} si cet opérateur passe outre les règles de ce véhicule} Oui par défaut. Sans effet quand le
     * réglage {@code permissions.operator_bypass} est faux : personne ne passe alors sans les droits.
     *
     * @param player un opérateur ({@code OwnershipService.isOperator})
     * @param vessel le véhicule
     */
    default boolean operatorsBypass(ServerPlayer player, Vessel vessel) {
        return true;
    }

    /**
     * {@return {@code true} si ce joueur peut envoyer ce véhicule en ce lieu} {@code true} par défaut. Vaut pour toute
     * destination, celles du moteur comprises (orbite, surface, véhicule, objet, région). Demandé après
     * {@link #mayCommand} et la règle du type de lieu ({@link DestinationType#allowed}), par
     * {@code VesselService.mayTravel} et {@code travel(player, ...)}. Un autre mod refuse par
     * {@code TravelPermissionEvent}.
     *
     * @param player      le joueur
     * @param vessel      le véhicule
     * @param destination le lieu
     */
    default boolean mayTravel(ServerPlayer player, Vessel vessel, Destination destination) {
        return true;
    }

    /**
     * {@return {@code true} si ce joueur peut monter à bord à ce poste} Par défaut : pour le poste
     * {@link CrewMember#PILOT}, le droit de commander ({@link #mayCommand}) ; pour un autre, le droit
     * {@link Actions#BOARD} auprès de son propriétaire, et sans propriétaire les opérateurs seuls. Demandé par
     * {@code VesselService.mayBoard} et avant qu'un joueur s'assoie à un siège ; {@code VesselService.board} ne vérifie
     * rien.
     *
     * @param player le joueur
     * @param vessel le véhicule
     * @param role   le poste
     */
    default boolean mayBoard(ServerPlayer player, Vessel vessel, Id role) {
        return CrewMember.PILOT.equals(role) ? mayCommand(player, vessel)
                : vessel.owner().map(owner -> SpaceApi.require(player.server).ownership()
                        .may(owner, player.getUUID(), Actions.BOARD)).orElse(false);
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
     * {@return le poste de qui s'assoit à ce siège} Par défaut : {@link CrewMember#PILOT} au siège de conduite,
     * {@link CrewMember#PASSENGER} ailleurs. Le poste suit le siège ; un poste propre à un mod, qu'aucun siège du corps
     * ne donne, est gardé.
     *
     * @param vessel le véhicule
     * @param seat   le siège
     */
    default Id role(Vessel vessel, BodySeat seat) {
        return seat.driver() ? CrewMember.PILOT : CrewMember.PASSENGER;
    }

    /**
     * {@return {@code true} si ce joueur peut quitter son siège de lui-même} Par défaut : pas en vol, le moteur ne
     * sachant pas y faire marcher ou flotter quelqu'un. Redemandé tant que le joueur essaie.
     *
     * @param player   le joueur
     * @param vessel   le véhicule
     * @param seat     le siège qu'il quitte
     * @param inFlight si le véhicule vole dans l'espace
     */
    default boolean mayLeaveSeat(ServerPlayer player, Vessel vessel, BodySeat seat, boolean inFlight) {
        return !inFlight;
    }

    /**
     * {@return {@code true} si le moteur immobilise son corps, dans une zone de vol, quand personne n'est à bord ni près
     * de lui} {@code true} par défaut ; sans effet si {@code flight.holdUnmanned} est à {@code false}. Un engin qu'un mod
     * mène sans joueur (drone, sonde) répond {@code false} et tient lui-même ses chunks chargés.
     *
     * @param vessel le véhicule
     */
    default boolean holdWhenUnattended(Vessel vessel) {
        return true;
    }

    /**
     * Appelé quand un corps est attaché au véhicule et prêt : là qu'un mod lui rend carburant, chargement ou commandes.
     * Même moment que {@code VesselBodyAttachedEvent}.
     *
     * @param server le serveur
     * @param vessel le véhicule
     * @param body   son corps
     * @param cause  d'où vient ce corps
     */
    default void bodyAttached(MinecraftServer server, Vessel vessel, VesselBody body, BodyCause cause) {
    }

    /**
     * Appelé quand un véhicule est détruit, avec son corps s'il en avait un : il reste, épave.
     *
     * @param server le serveur
     * @param vessel le véhicule
     */
    default void bodyLost(MinecraftServer server, Vessel vessel) {
    }

    /**
     * Appelé quand le corps d'un véhicule ne se retrouve pas ({@link Vessel#bodyMissing}). Rien n'est perdu : un mod peut
     * attendre, ou demander {@code VesselService.repair}.
     *
     * @param server le serveur
     * @param vessel le véhicule
     */
    default void bodyMissing(MinecraftServer server, Vessel vessel) {
    }

    /**
     * Appelé quand un trajet se termine, joueur présent ou non.
     *
     * @param server le serveur
     * @param vessel le véhicule, à l'arrêt à sa destination, ou dans le monde si elle est une surface
     */
    default void arrived(MinecraftServer server, Vessel vessel) {
    }

    /**
     * {@return what a vessel is made of: its shape, its mass, what it meets} By default nothing, and searches then see
     * a point.
     *
     * <p>Kept until the vessel is written (the moves of a flight do not count) or {@code SpatialService.refresh} is
     * called. When this throws, the last answer is kept, and it is asked again about a minute later. It must not search
     * space.
     *
     * @param vessel the vessel
     */
    default PhysicalProfile physics(Vessel vessel) {
        return PhysicalProfile.NONE;
    }
}
