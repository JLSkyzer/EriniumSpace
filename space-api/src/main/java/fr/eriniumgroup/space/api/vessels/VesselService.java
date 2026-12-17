package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Les véhicules du serveur.
 *
 * <p><strong>Droits.</strong> Seul {@link #travel(ServerPlayer, UUID, Destination)} en vérifie un ; {@link #mayCommand},
 * {@link #mayTravel} et {@link #mayBoard} répondent à la question. Toutes les autres méthodes, {@link #board} et
 * {@link #leave} comprises, exécutent la demande sans rien vérifier, même quand l'entité est un joueur : c'est à
 * l'appelant de le faire quand la demande vient d'un joueur.
 *
 * <p><strong>Erreurs.</strong> Celles qui changent un véhicule lèvent {@link IllegalArgumentException} s'il n'existe
 * pas, et {@link SpaceRefusedException} si un mod annule l'événement correspondant.
 *
 * <p><strong>Événements.</strong> Création : {@code VesselCreateEvent} ; {@link #travel}, {@link #redirect} :
 * {@code VesselDepartEvent} ; {@link #abort}, {@link #park}, {@link #release}, {@link #land} : {@code VesselPlaceEvent} ;
 * {@link #transfer}, {@link #board}, {@link #leave}, {@link #remove} : l'événement du même nom ; {@link #dock} :
 * {@code VesselDockEvent} ; {@link #undock} : {@code VesselUndockEvent}. {@link #drive}, {@link #rename},
 * {@link #setData}, {@link #attach}, {@link #detach} et {@link #repair} n'en publient aucun.
 *
 * <p><strong>Corps.</strong> Toute méthode qui sort un véhicule d'un monde retire son corps, sauf un corps qui dure
 * ({@link VesselBodyProvider#persistent}) : lui n'est retiré que par {@link #remove}.
 */
public interface VesselService {

    /**
     * {@return une demande de véhicule, à compléter}
     *
     * @param type le type
     */
    VesselRequest request(Id type);

    /**
     * {@return le véhicule de cet identifiant}
     *
     * @param id l'identifiant
     */
    Optional<Vessel> get(UUID id);

    /** {@return tous les véhicules} */
    Collection<Vessel> all();

    /**
     * {@return les véhicules d'un propriétaire}
     *
     * @param owner le propriétaire
     */
    Collection<Vessel> ownedBy(Owner owner);

    /**
     * {@return le véhicule à bord duquel se trouve cette entité ; une entité n'est à bord que d'un seul à la fois}
     *
     * @param entity l'UUID de l'entité, présente ou non
     */
    Optional<Vessel> vesselOf(UUID entity);

    /**
     * {@return le corps du véhicule dans un monde, vide s'il n'en a pas en ce moment}
     *
     * @param id le véhicule
     */
    Optional<VesselBody> bodyOf(UUID id);

    /**
     * {@return le véhicule, parti vers la destination} Depuis l'arrêt, un monde, la dérive ou le pilotage. Un trajet vers
     * une surface se termine par l'entrée d'atmosphère : le véhicule passe dans son monde, à l'altitude d'arrivée ; si
     * elle est annulée, il reste à l'arrêt à ce lieu.
     *
     * @param id le véhicule
     * @param to la destination
     * @throws SpaceRefusedException s'il est déjà en route, si le lieu est inatteignable, si son planificateur refuse ou
     *                               si un mod annule
     */
    Vessel travel(UUID id, Destination to);

    /**
     * {@return le véhicule, parti vers la nouvelle destination depuis sa position actuelle}
     *
     * @param id le véhicule, en route ou non
     * @param to la destination
     */
    Vessel redirect(UUID id, Destination to);

    /**
     * {@return la durée en secondes d'univers d'un trajet vers ce lieu, sans rien changer ; vide si le véhicule ne peut
     * pas y aller d'où il est}
     *
     * @param id le véhicule
     * @param to le lieu
     * @throws IllegalArgumentException si le véhicule n'existe pas
     */
    OptionalDouble estimate(UUID id, Destination to);

    /**
     * {@return le véhicule, libre à sa position actuelle ; inchangé s'il n'était pas en route}
     *
     * @param id le véhicule
     */
    Vessel abort(UUID id);

    /**
     * {@return le véhicule, mis à l'arrêt en ce lieu sans trajet}
     *
     * @param id le véhicule
     * @param at le lieu
     */
    Vessel park(UUID id, Destination at);

    /**
     * {@return le véhicule, abandonné à ce mouvement}
     *
     * @param id     le véhicule
     * @param anchor la place qu'il suit
     */
    Vessel release(UUID id, Anchor anchor);

    /**
     * {@return le véhicule, placé dans le monde d'une surface sans trajet} La surface n'ajuste rien : la place est prise
     * telle quelle.
     *
     * @param id      le véhicule
     * @param body    l'astre
     * @param surface la surface
     * @param at      la place dans le monde
     * @throws IllegalArgumentException si l'astre ou la surface est inconnu, ou la place hors de la surface
     */
    Vessel land(UUID id, Id body, Id surface, WorldPos at);

    /**
     * Donne la pose d'un véhicule piloté par un mod dans l'espace. Appelable à chaque tick : rien n'est écrit sur disque à
     * ce rythme, et aucun événement n'est publié. Un véhicule à l'arrêt, libre ou piloté devient piloté à cette pose.
     *
     * @param id   le véhicule
     * @param pose sa pose
     * @throws SpaceRefusedException ({@link SpaceRefusedException#BUSY}) s'il est en route ({@link #abort} d'abord), dans
     *                               un monde ou doté d'un corps : le corps fait foi, on le déplace par
     *                               {@link #bodyOf}
     */
    void drive(UUID id, Pose pose);

    /**
     * {@return le véhicule, passé à un autre propriétaire}
     *
     * @param id le véhicule
     * @param to le propriétaire, {@code null} pour aucun
     */
    Vessel transfer(UUID id, @Nullable Owner to);

    /**
     * {@return {@code true} si l'entité est à bord après l'appel ; {@code false} s'il n'y a plus de place, si elle est à
     * bord d'un autre véhicule ou si un mod annule} Pour une entité déjà à bord, change son rôle. Ne vérifie aucun droit.
     * Si le corps a des sièges, l'entité est aussi assise au premier libre, dès qu'ils sont connus ; sans siège libre,
     * elle est à bord sans être assise. {@link #leave} la relève.
     *
     * @param id     le véhicule
     * @param entity l'entité
     * @param role   son poste
     */
    boolean board(UUID id, Entity entity, Id role);

    /**
     * Fait descendre une entité, présente ou non. Sans effet si elle n'est pas à bord. Ne vérifie aucun droit.
     *
     * @param id     le véhicule
     * @param entity son UUID
     */
    void leave(UUID id, UUID entity);

    /**
     * Fait descendre une entité.
     *
     * @param id     le véhicule
     * @param entity l'entité
     */
    default void leave(UUID id, Entity entity) {
        leave(id, entity.getUUID());
    }

    /**
     * {@return le véhicule avec ces données, à la version actuelle de son type} Les attaches ne bougent pas.
     *
     * @param id   le véhicule
     * @param data les données, copiées
     * @throws SpaceRefusedException ({@link SpaceRefusedException#NEWER_DATA}) si les données en place viennent d'une
     *                               version plus récente du mod
     */
    Vessel setData(UUID id, CompoundTag data);

    /**
     * {@return le véhicule avec cette attache posée ou remplacée, à la version actuelle de son type}
     *
     * @param id   le véhicule
     * @param key  un {@link VesselAttachmentType} déclaré
     * @param data ses données, copiées
     * @throws IllegalArgumentException si l'attache n'est pas déclarée
     * @throws SpaceRefusedException    ({@link SpaceRefusedException#NEWER_DATA}) si l'attache en place vient d'une
     *                                  version plus récente du mod
     */
    Vessel attach(UUID id, Id key, CompoundTag data);

    /**
     * {@return le véhicule sans cette attache ; inchangé s'il ne l'avait pas}
     *
     * @param id  le véhicule
     * @param key l'identifiant de l'attache, déclarée ou non
     */
    Vessel detach(UUID id, Id key);

    /**
     * {@return le véhicule renommé}
     *
     * @param id   le véhicule
     * @param name son nom
     */
    Vessel rename(UUID id, Label name);

    /**
     * {@return le véhicule, dont l'épave est remise en état : il recevra un corps neuf à sa place ; inchangé s'il n'est
     * pas une épave} Ne coûte rien et ne vérifie aucun droit.
     *
     * @param id le véhicule
     */
    Vessel repair(UUID id);

    /**
     * {@return le résultat de l'amarrage des deux véhicules par leurs corps}
     *
     * @param vessel      un véhicule
     * @param socket      une prise de son corps
     * @param other       l'autre véhicule
     * @param otherSocket une prise de son corps
     * @throws IllegalArgumentException si l'un des véhicules n'existe pas
     */
    DockResult dock(UUID vessel, String socket, UUID other, String otherSocket);

    /**
     * Détache ce qui tient à cette prise. Sans effet si elle est libre ou que le véhicule n'a pas de corps.
     *
     * @param vessel le véhicule
     * @param socket une prise de son corps
     * @throws IllegalArgumentException si le véhicule n'existe pas
     */
    void undock(UUID vessel, String socket);

    /**
     * {@return les amarrages actuels d'un véhicule ; vide s'il n'a pas de corps ou n'existe pas}
     *
     * @param vessel le véhicule
     */
    List<BodyLink> links(UUID vessel);

    /**
     * Retire un véhicule. L'équipage descend d'abord. Sans effet s'il n'existe pas.
     *
     * @param id le véhicule
     */
    void remove(UUID id);

    /**
     * {@return {@code true} si ce joueur peut commander ce véhicule : un opérateur toujours, sinon selon son type ;
     * {@code false} s'il n'existe pas, ou si le type est inconnu et que le joueur n'est pas opérateur}
     *
     * @param player le joueur
     * @param id     le véhicule
     */
    boolean mayCommand(ServerPlayer player, UUID id);

    /**
     * {@return {@code true} si ce joueur peut commander ce véhicule et que la destination l'y autorise ; un opérateur
     * passe toujours}
     *
     * @param player le joueur
     * @param id     le véhicule
     * @param to     la destination
     */
    boolean mayTravel(ServerPlayer player, UUID id, Destination to);

    /**
     * {@return {@code true} si ce joueur peut monter à bord à ce poste : un opérateur toujours, sinon selon son type}
     *
     * @param player le joueur
     * @param id     le véhicule
     * @param role   le poste
     */
    boolean mayBoard(ServerPlayer player, UUID id, Id role);

    /**
     * {@return le véhicule parti, après vérification des droits du joueur} La forme à employer pour toute demande venue
     * d'un joueur.
     *
     * @param commander le joueur qui demande
     * @param id        le véhicule
     * @param to        la destination
     * @throws SpaceRefusedException s'il n'a pas le droit
     */
    default Vessel travel(ServerPlayer commander, UUID id, Destination to) {
        if (!mayTravel(commander, id, to)) {
            throw new SpaceRefusedException(SpaceRefusedException.NOT_ALLOWED,
                    commander.getGameProfile().getName() + " may not send vessel " + id + " to " + to);
        }
        return travel(id, to);
    }
}
