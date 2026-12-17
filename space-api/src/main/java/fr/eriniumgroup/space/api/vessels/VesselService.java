package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Les véhicules du serveur.
 *
 * <p>Sauf celles qui prennent un joueur, les méthodes exécutent la demande sans vérifier de droit : c'est à
 * l'appelant de le faire quand la demande vient d'un joueur. Toutes celles qui changent un véhicule lèvent
 * {@link IllegalArgumentException} s'il n'existe pas, et {@link SpaceRefusedException} si un mod annule
 * l'événement correspondant.
 */
public interface VesselService {

    /**
     * {@return le véhicule créé, à l'arrêt}
     *
     * @param type  son type
     * @param owner son propriétaire, {@code null} pour aucun
     * @param name  son nom
     * @param at    le lieu où il apparaît
     * @throws IllegalArgumentException si le type ou le lieu est inconnu
     * @throws SpaceRefusedException    si la limite par propriétaire est atteinte ou si un mod annule
     */
    Vessel create(Id type, @Nullable Owner owner, Label name, Destination at);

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
     * {@return le véhicule, parti vers la destination} Depuis l'arrêt, la dérive ou le pilotage.
     *
     * @param id le véhicule
     * @param to la destination
     * @throws SpaceRefusedException s'il est déjà en route, si le lieu est inatteignable ou si un mod annule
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
     * Donne la pose d'un véhicule piloté par un mod. Appelable à chaque tick : rien n'est écrit sur disque à ce rythme,
     * et aucun événement n'est publié.
     *
     * @param id   le véhicule
     * @param pose sa pose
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
     * bord d'un autre véhicule ou si un mod annule} Pour une entité déjà à bord, change son rôle.
     *
     * @param id     le véhicule
     * @param entity l'entité
     * @param role   son poste
     */
    boolean board(UUID id, Entity entity, Id role);

    /**
     * Fait descendre une entité, présente ou non. Sans effet si elle n'est pas à bord.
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
     * {@return le véhicule avec ces données, à la version actuelle de son type}
     *
     * @param id   le véhicule
     * @param data les données, copiées
     */
    Vessel setData(UUID id, CompoundTag data);

    /**
     * {@return le véhicule renommé}
     *
     * @param id   le véhicule
     * @param name son nom
     */
    Vessel rename(UUID id, Label name);

    /**
     * Retire un véhicule. L'équipage descend d'abord. Sans effet s'il n'existe pas.
     *
     * @param id le véhicule
     */
    void remove(UUID id);

    /**
     * {@return {@code true} si ce joueur peut commander ce véhicule, selon son type ; {@code false} s'il n'existe pas ou
     * si le type est inconnu}
     *
     * @param player le joueur
     * @param id     le véhicule
     */
    boolean mayCommand(ServerPlayer player, UUID id);

    /**
     * {@return {@code true} si ce joueur peut commander ce véhicule et que la destination l'y autorise}
     *
     * @param player le joueur
     * @param id     le véhicule
     * @param to     la destination
     */
    boolean mayTravel(ServerPlayer player, UUID id, Destination to);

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
