package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * Un corps qui se pilote : il a des vitesses, des sièges, et peut avoir une réserve d'énergie et des attaches. Appelé
 * depuis le fil du serveur. Un corps du moteur ({@code eriniumspace:axion}) en est un ; on le reconnaît par
 * {@code bodyOf(id).filter(PilotableBody.class::isInstance)}.
 */
public interface PilotableBody extends VesselBody {

    /** {@return sa vitesse dans son monde, en mètres par seconde réelle ; un bloc vaut un mètre hors échelle} */
    Vec3d velocity();

    /** {@return sa vitesse de rotation dans son monde : axe multiplié par les radians par seconde} */
    Vec3d angularVelocity();

    /** {@return les mètres d'espace parcourus par bloc de monde au dernier tick ; 1 sans échelle} */
    double distanceFactor();

    /** {@return {@code true} s'il touche le sol} */
    boolean grounded();

    /**
     * Impose ses vitesses.
     *
     * @param velocity        dans son monde, en mètres par seconde réelle
     * @param angularVelocity axe multiplié par les radians par seconde
     */
    void setMotion(Vec3d velocity, Vec3d angularVelocity);

    /**
     * Le déplace dans son monde ; ceux qui sont dessus le suivent.
     *
     * @param at         la place voulue, dans le monde où il est
     * @param keepMotion s'il garde ses vitesses
     * @throws IllegalArgumentException si la place est d'un autre monde
     */
    void moveTo(WorldPos at, boolean keepMotion);

    /**
     * {@return le corps arrivé dans l'autre monde, occupants compris ; vide si c'est refusé, le corps étant alors
     * inchangé} L'objet rendu remplace celui-ci, qui n'est plus valable.
     *
     * @param to le monde d'arrivée
     * @param at la place voulue, dans ce monde
     */
    Optional<PilotableBody> changeWorld(ServerLevel to, WorldPos at);

    /**
     * L'immobilise pour cette cause, jusqu'à {@link #unhold}. Plusieurs causes se cumulent.
     *
     * @param cause qui le retient
     */
    void hold(Id cause);

    /**
     * Retire cette cause d'immobilité.
     *
     * @param cause celle donnée à {@link #hold}
     */
    void unhold(Id cause);

    /** {@return les noms de ses sièges ; vide tant qu'il n'est pas prêt} */
    List<String> seats();

    /**
     * {@return l'UUID de qui est assis là}
     *
     * @param seat un des {@link #seats}
     */
    Optional<UUID> occupant(String seat);

    /**
     * {@return {@code true} si l'entité y est assise après l'appel} Les règles des sièges s'appliquent : voir
     * {@link VesselType#mayBoard}.
     *
     * @param seat   un des {@link #seats}
     * @param entity l'entité
     */
    boolean sit(String seat, Entity entity);

    /**
     * La fait se lever, quoi qu'en disent les règles. Sans effet si elle n'est assise à aucun de ses sièges.
     *
     * @param entity l'entité
     */
    void unseat(Entity entity);

    /** {@return ses réserves d'énergie, vide s'il n'en dit rien} */
    Optional<EnergyReading> energy();

    /**
     * {@return le résultat de l'amarrage de cette prise à une prise de l'autre corps, dans le même monde}
     *
     * @param socket      une prise de ce corps
     * @param other       l'autre corps
     * @param otherSocket une prise de l'autre
     */
    DockResult dock(String socket, PilotableBody other, String otherSocket);

    /**
     * Détache ce qui tient à cette prise. Sans effet si elle est libre.
     *
     * @param socket une prise de ce corps
     */
    void undock(String socket);

    /** {@return ses amarrages actuels} */
    List<BodyLink> links();
}
