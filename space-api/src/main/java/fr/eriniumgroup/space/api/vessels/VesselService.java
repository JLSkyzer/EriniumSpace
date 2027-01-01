package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.spatial.Displacement;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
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
 * <p><strong>Droits.</strong> Seules les formes qui nomment un joueur ({@link #travel(ServerPlayer, UUID, Destination)},
 * {@link #dock(ServerPlayer, UUID, String, UUID, String)}, {@link #undock(ServerPlayer, UUID, String)}) en vérifient un ;
 * {@link #mayCommand},
 * {@link #mayTravel} et {@link #mayBoard} répondent à la question. Toutes les autres méthodes, {@link #board} et
 * {@link #leave} comprises, exécutent la demande sans rien vérifier, même quand l'entité est un joueur : c'est à
 * l'appelant de le faire quand la demande vient d'un joueur.
 *
 * <p><strong>Erreurs.</strong> Celles qui changent un véhicule lèvent {@link IllegalArgumentException} s'il n'existe
 * pas, et {@link SpaceRefusedException} si un mod annule l'événement correspondant.
 *
 * <p><strong>Événements.</strong> Création : {@code VesselCreateEvent} ; {@link #travel}, {@link #redirect} :
 * {@code VesselDepartEvent} ; {@link #abort}, {@link #park}, {@link #release}, {@link #land}, {@link #fly} : {@code VesselPlaceEvent} ;
 * {@link #transfer}, {@link #board}, {@link #leave}, {@link #remove} : l'événement du même nom ; {@code dock} :
 * {@code VesselDockEvent} ; {@code undock} : {@code VesselUndockEvent} ; {@link #wreck} : {@code VesselBodyLostEvent}.
 * {@link #drive}, {@link #rename}, {@link #setData}, {@link #attach}, {@link #detach}, {@link #repair}, {@link #freeBody} et
 * {@link #forgetBody} n'en publient aucun ; le corps que {@link #repair} fait faire est annoncé par
 * {@code VesselBodyAttachedEvent}.
 *
 * <p>Les méthodes ajoutées après la publication arrivent avec une implémentation par défaut.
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
     * {@return le véhicule, parti vers la destination} Depuis l'arrêt, un monde, la dérive ou le pilotage, jamais une
     * épave. Un trajet vers
     * une surface se termine par l'entrée d'atmosphère : le véhicule passe dans son monde, à l'altitude d'arrivée ; si
     * elle est annulée, il reste à l'arrêt à ce lieu.
     *
     * @param id le véhicule
     * @param to la destination
     * @throws SpaceRefusedException s'il est déjà en route, si c'est une épave, si le lieu est inatteignable, si son
     *                               planificateur refuse ou si un mod annule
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
     * {@return le véhicule, mis dans un état du mod} Il suit l'ancrage de cet état, et y reste tant qu'on ne l'en sort pas
     * ({@link #park}, {@link #release}, {@link #travel}…). Ce qui lui est amarré l'accompagne.
     *
     * @param id    le véhicule
     * @param state son état
     */
    Vessel enter(UUID id, VesselState.Custom state);

    /**
     * {@return le véhicule, placé dans le monde d'une surface sans trajet} La surface n'ajuste rien : la place est prise
     * telle quelle. Ce qui lui est amarré ou attelé l'accompagne, amarré, dans ce monde ou dans un autre
     * ({@code VesselTowEvent}, réglage {@code vessels.dockedMoveTogether}).
     *
     * @param id      le véhicule
     * @param body    l'astre
     * @param surface la surface
     * @param at      la place dans le monde
     * @throws IllegalArgumentException si l'astre ou la surface est inconnu, ou la place hors de la surface
     * @throws SpaceRefusedException    ({@link SpaceRefusedException#BUSY}) si un lien à défaire (vers un amarré laissé
     *                                  sur place) ne peut pas l'être
     */
    Vessel land(UUID id, Id body, Id surface, WorldPos at);

    /**
     * {@return le véhicule, en vol à cette place de l'espace avec un corps dans la zone de vol du système} La place se
     * compte depuis {@code around} et le suit. Un véhicule à l'arrêt, libre, piloté ou posé sans corps qui dure reçoit
     * un corps quand sa case est chargée ({@link VesselBodyProvider#embodyInFlight}) ; un véhicule déjà en vol est
     * seulement déplacé dans l'espace, sans rien bouger dans la zone. Le moteur tient ensuite son état d'après le corps.
     * Ce qui lui est amarré l'accompagne, comme pour {@link #land}. Publie {@code VesselPlaceEvent}.
     *
     * @param id     le véhicule
     * @param around ce depuis quoi {@code offset} est compté : un astre, un système, ou tout ce qui a une pose
     * @param offset mètres d'espace depuis {@code around}
     * @throws IllegalArgumentException si le véhicule n'existe pas
     * @throws SpaceRefusedException    ({@link SpaceRefusedException#BUSY}) s'il est en route, ou si un lien à défaire ne
     *                                  peut pas l'être,
     *                                  ({@link SpaceRefusedException#WRECKED}) si c'est une épave,
     *                                  ({@link SpaceRefusedException#UNREACHABLE}) si {@code around} n'a pas de pose,
     *                                  si son système n'a pas de zone de vol, ou si son corps qui dure est dans un autre
     *                                  monde
     */
    Vessel fly(UUID id, Ref around, Vec3d offset);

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
     * Le même, en disant comment il est arrivé là : c'est ce qui décide de ce qu'il a pu heurter en chemin. Sans le dire,
     * le moteur le devine d'après sa vitesse : voir {@code collisions.pathTolerance}.
     *
     * @param id   le véhicule
     * @param pose sa pose
     * @param how  un trajet ou un saut
     * @throws SpaceRefusedException comme {@link #drive(UUID, Pose)}
     */
    default void drive(UUID id, Pose pose, Displacement how) {
        drive(id, pose);
    }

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
     * Si le corps a des sièges, l'entité est aussi assise dès qu'ils sont connus : à un siège qui donne ce rôle
     * ({@link VesselType#role}), à défaut à un siège libre qui n'est pas de conduite. On n'assoit au siège de conduite que
     * le rôle que ce siège donne. Sans siège libre qui convienne, elle est à bord sans être assise. {@link #leave} la
     * relève.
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
     * Change le type d'un véhicule : un engin qui se déploie, des modules qui deviennent une station. Il garde son
     * identifiant, son nom, son propriétaire, son équipage, son état, ses données, ses attaches et son corps ; les règles
     * du nouveau type valent dès maintenant.
     *
     * @param id   le véhicule
     * @param type un type déclaré
     * @return le véhicule tel qu'il est devenu
     * @throws IllegalArgumentException si le véhicule n'existe pas ou si le type n'est pas déclaré
     */
    Vessel retype(UUID id, Id type);

    /**
     * {@return le véhicule, qui n'est plus une épave ; inchangé s'il n'en est pas une et que son corps n'est pas introuvable
     * ({@link Vessel#bodyMissing})} Ne coûte rien et ne vérifie aucun droit.
     *
     * <p>Une épave reprend le corps qui dure qu'elle avait laissé dans le monde, avec ses blocs et sa cargaison : tout de suite
     * s'il est chargé, sinon quand il le sera. Le véhicule est alors là où est ce corps, que quelqu'un a pu mener ailleurs, et
     * ceux qui y sont assis sont jugés comme s'ils y montaient : de l'équipage s'ils en ont le droit, relevés sinon. Il reçoit
     * un corps neuf si le sien est détruit, n'était pas de ceux qui durent, a été pris par un autre véhicule, ou ne se retrouve
     * pas à sa dernière place une fois celle-ci chargée depuis {@code vessels.bodySearchTicks} ticks. Une réparation qui attend
     * son corps survit à un redémarrage.
     *
     * <p><strong>Un monde ou un fournisseur de corps qui n'est plus là.</strong> Le corps qui en dépend ne reviendra pas : un
     * neuf le remplace, d'une épave comme d'un véhicule sain. Le moteur distingue « disparu » de « pas encore là » ainsi. Un
     * monde créé par {@code DimensionService} et fermé se rouvrira : on l'attend, aussi longtemps qu'il le faut. De même du
     * fournisseur du moteur, tant qu'AxionEngine manque. Tout autre monde qui n'est pas ouvert, et tout fournisseur qu'aucun mod
     * n'a déclaré ({@code RegisterSpaceEvent}, avant que le serveur ne commence), est tenu pour disparu s'il n'est toujours pas
     * là au bout de {@code vessels.bodySearchTicks} ticks : un mod qui ouvre ses mondes un peu après le démarrage a ce temps
     * pour le faire.
     *
     * <p>Un véhicule posé, ou en vol, dans le monde disparu lui-même est réparé, mais n'a nulle part où recevoir un corps : il
     * l'a dès qu'il est mis ailleurs, par {@link #land} ou {@link #fly}. Avant que son ancien corps ne soit tenu pour disparu,
     * ces deux méthodes refusent ({@link SpaceRefusedException#UNREACHABLE}).
     *
     * <p>Un corps introuvable ({@link Vessel#bodyMissing}) est remplacé par un neuf. L'ancien, s'il reparaît, est immobilisé,
     * jamais retiré, jusqu'à {@link #freeBody}.
     *
     * <p>S'il a des points ({@code IntegrityService}), ses composants vitaux qui n'en avaient plus les retrouvent tous :
     * sans cela, le premier coup en referait une épave. Les autres restent comme ils sont.
     *
     * <p>Dans un lot d'écritures, le corps n'est repris ou fait que lorsque le lot est acquis, et un seul même si le véhicule y
     * est réparé plusieurs fois.
     *
     * @param id le véhicule
     */
    Vessel repair(UUID id);

    /**
     * Déclare un véhicule perdu : il devient une épave, son équipage le quitte, et il n'a plus de corps jusqu'à
     * {@link #repair}. C'est ce que fait le moteur d'un véhicule dont les composants vitaux n'ont plus de points. Un corps qui
     * dure reste dans le monde avec ses blocs et sa cargaison, rendu à lui-même : le moteur ne le tient ni ne le mène plus, et
     * n'importe qui peut s'y asseoir. Un autre disparaît. Un véhicule sans corps devient une épave aussi. Sans effet s'il en est
     * déjà une.
     *
     * <p>En route, son trajet s'arrête là : il dérive d'où il en est, et n'arrive pas ({@code VesselArriveEvent}).
     *
     * <p>Dans un lot d'écritures, l'équipage le quitte et les mods l'apprennent quand le lot est acquis.
     *
     * @param id le véhicule
     * @return le véhicule
     */
    Vessel wreck(UUID id);

    /**
     * Un corps est détruit : le véhicule à qui il est devient une épave, comme par {@link #wreck}, et {@link #repair} lui en
     * fera un neuf sans chercher l'ancien. Le fournisseur de corps d'un mod l'appelle pour les siens, le moteur pour ceux
     * d'AxionEngine. Vaut aussi pour le corps qu'une épave a laissé dans le monde, même une fois sa fiche retirée : il n'occupe
     * plus sa place.
     *
     * <p>Un corps peut survivre à sa fiche ou passer à un autre véhicule : sa clé dit duquel on parle. Si ce n'est plus celui de
     * ce véhicule, ou si le véhicule n'existe plus, aucun véhicule ne change, et rien n'est levé.
     *
     * <pre>{@code
     * // Chez le mod, quand un de ses engins meurt :
     * space.vessels().bodyDestroyed(craft.madeFor, craft.key().orElse(null));
     * }</pre>
     *
     * @param id  le véhicule pour lequel ce corps a été fait
     * @param key ce que le corps disait de lui ({@link VesselBody#key}), {@code null} s'il n'en disait rien
     * @return vrai si c'était le corps de ce véhicule, ou celui que son épave avait laissé
     */
    boolean bodyDestroyed(UUID id, @Nullable UUID key);

    /**
     * {@return les corps qui durent, restés dans les mondes, et que plus aucun véhicule ne mène} Ce sont ceux d'épaves dont la
     * fiche est retirée, ceux qu'un véhicule ne retrouvait pas et qu'on a remplacés, les engins dont la fiche manque, et les
     * seconds exemplaires d'un engin nés d'un arrêt brutal. Celui qu'une épave attend encore n'y est pas
     * ({@link Vessel#bodyKey}). Le moteur n'en efface aucun et n'y met aucun véhicule dans la zone de vol.
     *
     * <p>Un engin dont la fiche n'existe plus est libre, comme après une copie des mondes sans les données du moteur. Il n'est
     * immobilisé que dans le doute : son véhicule en a un autre, un autre exemplaire porte la même clé, ou quelque chose de la
     * sauvegarde ne se lit pas (la fiche d'un véhicule, un fichier abîmé mis de côté) et c'est peut-être la sienne. Rien d'autre
     * que {@link #freeBody} ne l'en sort, sauf un véhicule qui le prend.
     *
     * <p>La liste survit aux redémarrages. Le corps d'un mod qui n'est pas chargé n'y est pas suivi : sa place est la dernière
     * connue, et seul son fournisseur sait s'il est là ({@link VesselBodyProvider#loaded}).
     */
    List<LeftBody> leftBodies();

    /**
     * Libère pour de bon un corps que plus aucun véhicule ne mène : il n'est plus immobilisé, et ne le sera plus en se
     * rechargeant ni après un redémarrage. Il reste dans {@link #leftBodies}, sans cause. Chargé ou non, il suffit de le dire une
     * fois. Ne vérifie aucun droit.
     *
     * <p><strong>Deux exemplaires du même engin.</strong> Après un arrêt brutal, un engin peut être dans deux mondes, ou dans un
     * autre que celui où le moteur le sait : il vient d'en changer et la sauvegarde n'a pas eu le temps de le dire. Celui qui
     * n'est pas où on le sait est immobilisé, et libérer l'un ne change rien à l'autre : chacun porte sa cargaison. Si une épave
     * (ou un véhicule réparé qui attend son engin) le connaît ailleurs et qu'il n'y est pas chargé, celui qu'on libère devient
     * celui qu'elle reprendra ; l'ancienne place reste dans la liste, libre, jusqu'à {@link #forgetBody}.
     *
     * <p>Le corps d'un mod, c'est son fournisseur qui l'immobilise, comme {@link VesselBodyProvider#replaced} le lui demande : il
     * apprend par {@link VesselBodyProvider#freed} qu'il est libre, et c'est à lui de le lâcher.
     *
     * <p>Dans un lot d'écritures, il n'est lâché que lorsque le lot est acquis.
     *
     * @param key       ce par quoi il se reconnaît ({@link LeftBody#key})
     * @param dimension le monde où il est ({@link LeftBody#at})
     * @return faux s'il n'est pas dans {@link #leftBodies} ; un corps déjà libre le reste
     */
    boolean freeBody(UUID key, Id dimension);

    /**
     * Oublie un corps que plus aucun véhicule ne mène et qui a disparu sans être détruit : son monde a été effacé à la main, ses
     * chunks refaits. Le moteur peut de nouveau mettre un véhicule à sa place. Ne retire rien d'un monde et ne vérifie aucun
     * droit. Un corps dont on sait la fin, lui, se dit par {@link #bodyDestroyed}.
     *
     * <p>Rien ne distingue un corps disparu d'un corps déchargé. Oublié à tort, il n'est pas perdu : un engin d'AxionEngine au nom
     * d'un véhicule est noté de nouveau quand il se recharge, libre ou immobilisé selon les règles de {@link #leftBodies} ; un
     * engin au nom de personne, qu'un mod avait donné à un véhicule, est alors lâché. Le corps d'un mod, lui, n'est pas noté de
     * nouveau. D'ici là, un véhicule peut recevoir sa case de la zone de vol.
     *
     * <p>Oublié, le second exemplaire de l'engin d'un véhicule sain peut devenir son corps, s'il se recharge alors que le vrai ne
     * l'est pas : c'est l'autre qui est immobilisé à son retour.
     *
     * @param key       ce par quoi il se reconnaît ({@link LeftBody#key})
     * @param dimension le monde où il était ({@link LeftBody#at})
     * @return faux s'il n'est pas dans {@link #leftBodies}, ou s'il est là ({@link LeftBody#loaded}) : chargé, il n'a pas disparu
     */
    boolean forgetBody(UUID key, Id dimension);

    /**
     * {@return le résultat de l'amarrage des deux véhicules par leurs corps} Ne vérifie aucun droit.
     *
     * <p>Sont refusés sans que les mods soient interrogés : un véhicule amarré à lui-même ou à un autre monde, trop loin
     * ({@code vessels.dockReach}), ou en passage entre deux mondes ({@code UNREACHABLE}, {@code REFUSED}), ou sans corps
     * ({@code NO_BODY}, aussi quand AxionEngine est absent ou désactivé : jamais d'exception). Les autres sont d'abord
     * soumis à {@link fr.eriniumgroup.space.api.event.VesselDockEvent}, que tout mod peut annuler ({@code REFUSED}) :
     * pour un corps d'AxionEngine, une fois l'attache jugée possible par le moteur (voir l'événement).
     *
     * <p>{@code vessels.dockReach} se mesure entre les origines des deux corps, pas entre leurs prises, et ne vaut que
     * pour cet appel : une attache posée par un geste ou par un autre mod directement chez AxionEngine n'est pas mesurée.
     *
     * @param vessel      un véhicule
     * @param socket      une prise de son corps
     * @param other       l'autre véhicule
     * @param otherSocket une prise de son corps
     * @param by          le joueur qui le demande, pour ceux qui écoutent ; {@code null} pour aucun
     * @throws IllegalArgumentException si l'un des véhicules n'existe pas
     */
    DockResult dock(UUID vessel, String socket, UUID other, String otherSocket, @Nullable ServerPlayer by);

    /**
     * {@return le résultat de l'amarrage, demandé par un mod de lui-même}
     *
     * @param vessel      un véhicule
     * @param socket      une prise de son corps
     * @param other       l'autre véhicule
     * @param otherSocket une prise de son corps
     */
    default DockResult dock(UUID vessel, String socket, UUID other, String otherSocket) {
        return dock(vessel, socket, other, otherSocket, null);
    }

    /**
     * {@return le résultat de l'amarrage, après vérification que le joueur commande les deux véhicules} La forme à
     * employer pour toute demande venue d'un joueur : on n'amarre pas le véhicule d'un autre à son insu.
     *
     * @param commander   le joueur qui demande
     * @param vessel      un véhicule
     * @param socket      une prise de son corps
     * @param other       l'autre véhicule
     * @param otherSocket une prise de son corps
     * @throws SpaceRefusedException s'il n'a pas le droit sur l'un des deux
     */
    default DockResult dock(ServerPlayer commander, UUID vessel, String socket, UUID other, String otherSocket) {
        for (UUID each : List.of(vessel, other)) {
            if (!mayCommand(commander, each)) {
                throw new SpaceRefusedException(SpaceRefusedException.NOT_ALLOWED,
                        commander.getGameProfile().getName() + " may not dock vessel " + each);
            }
        }
        return dock(vessel, socket, other, otherSocket, commander);
    }

    /**
     * Détache ce qui tient à cette prise. Ne vérifie aucun droit.
     *
     * @param vessel le véhicule
     * @param socket une prise de son corps
     * @param by     le joueur qui le demande, pour ceux qui écoutent ; {@code null} pour aucun
     * @return {@code true} si quelque chose y tenait et ne tient plus ; {@code false} si la prise est libre, si le
     *         véhicule n'a pas de corps ou si un mod annule
     * @throws IllegalArgumentException si le véhicule n'existe pas
     */
    boolean undock(UUID vessel, String socket, @Nullable ServerPlayer by);

    /**
     * {@return {@code true} si la prise a été libérée, à la demande d'un mod de lui-même}
     *
     * @param vessel le véhicule
     * @param socket une prise de son corps
     */
    default boolean undock(UUID vessel, String socket) {
        return undock(vessel, socket, (ServerPlayer) null);
    }

    /**
     * {@return {@code true} si la prise a été libérée, après vérification que le joueur commande le véhicule}
     *
     * @param commander le joueur qui demande
     * @param vessel    le véhicule
     * @param socket    une prise de son corps
     * @throws SpaceRefusedException s'il n'a pas le droit
     */
    default boolean undock(ServerPlayer commander, UUID vessel, String socket) {
        if (!mayCommand(commander, vessel)) {
            throw new SpaceRefusedException(SpaceRefusedException.NOT_ALLOWED,
                    commander.getGameProfile().getName() + " may not undock vessel " + vessel);
        }
        return undock(vessel, socket, commander);
    }

    /**
     * {@return ce qui tient aux prises du corps d'un véhicule ; vide s'il n'a pas de corps ou n'existe pas}
     *
     * @param vessel le véhicule
     */
    List<BodyLink> links(UUID vessel);

    /**
     * Retire un véhicule et son corps. L'équipage descend d'abord. Le corps qu'une épave avait laissé dans le monde y reste :
     * il n'est plus à elle. Sans effet s'il n'existe pas. Dans un lot d'écritures, l'équipage ne descend et le corps ne s'en va
     * que lorsque le lot est acquis.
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
