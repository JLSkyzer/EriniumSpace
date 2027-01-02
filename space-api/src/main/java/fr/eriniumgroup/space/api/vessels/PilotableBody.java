package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * Un corps qui se pilote : il a des vitesses, des sièges, et peut avoir une réserve d'énergie et des attaches. Appelé
 * depuis le fil du serveur. Un corps du moteur ({@code eriniumspace:axion}) en est un ; on le reconnaît par
 * {@code bodyOf(id).filter(PilotableBody.class::isInstance)}.
 *
 * <p><strong>Compatibilité.</strong> Les mods peuvent l'implémenter : toute méthode ajoutée à cette interface ou à
 * {@link VesselBody} après sa publication arrive avec une implémentation par défaut, qui ne fait rien ou ne sait rien.
 * Un corps n'a à écrire que ce qui le concerne.
 */
public interface PilotableBody extends VesselBody {

    /**
     * {@return sa vitesse dans son monde, en mètres par seconde réelle ; un bloc vaut un mètre hors échelle} Sous une
     * échelle, il ne parcourt que {@code velocity() / distanceFactor()} blocs par seconde : la vitesse, elle, reste la
     * vraie, et c'est aussi celle dans l'espace.
     */
    Vec3d velocity();

    /**
     * Donne à son corps une impulsion, qui change sa vitesse et, hors de son centre de masse, le fait tourner. C'est ce
     * que fait le choc d'une météorite ({@code MeteorVehicleHitEvent}). Sans effet par défaut : un corps qui ne se pousse
     * pas.
     *
     * @param impulse en N·s, dans le repère du monde
     * @param at      le point du monde où elle s'applique, en blocs
     */
    default void applyImpulse(Vec3d impulse, Vec3d at) {
    }

    /**
     * Lui donne un choc, qui l'abîme comme lui seul sait le faire : ses pièces y perdent de leur santé ({@link #parts}), sa
     * coque peut se creuser. Il n'en est pas poussé : voir {@link #applyImpulse}. C'est par là qu'une météorite abîme un engin
     * dont le mod a relié les composants à des pièces ({@code IntegrityLayout.Builder.axionPart}). Ce que le choc a fait peut
     * ne se lire qu'au tick suivant.
     *
     * @param impact le choc
     * @return {@code true} s'il le prend ; {@code false} s'il ne s'abîme pas de lui-même, et par défaut : le moteur ôte alors
     *         des points au véhicule
     */
    default boolean impact(BodyImpact impact) {
        return false;
    }

    /**
     * {@return ses pièces qui ont une santé, et ce qu'il en reste ; aucune par défaut} Un composant du véhicule qui nomme l'une
     * d'elles ({@code IntegrityLayout.Builder.axionPart}) la suit : voir {@code damage.axion.link}. Lu aussi une dernière fois
     * quand le corps vient de quitter le monde : il rend alors ce qu'il savait.
     */
    default List<BodyPart> parts() {
        return List.of();
    }

    /**
     * Pose la santé d'une pièce : réparer, abîmer, ou rendre à un corps neuf ce qu'il avait. Elle peut ne se lire qu'au tick
     * suivant.
     *
     * @param name   le nom d'une pièce de {@link #parts}
     * @param health sa santé, de {@code 0} (détruite) à {@code 1} (intacte)
     * @return {@code true} si cette pièce existe ; {@code false} par défaut
     * @throws IllegalArgumentException si la santé n'est pas entre 0 et 1
     */
    default boolean setPart(String name, double health) {
        return false;
    }

    /**
     * {@return où ce segment rencontre ce corps, d'après sa forme vraie ; vide s'il ne le rencontre pas, si un autre corps
     * est devant, et par défaut} Une réponse {@linkplain BodyHit#approximate() approchée} dit que la forme vraie n'a pas pu
     * être lue.
     *
     * @param from le départ, en blocs, dans le monde du corps
     * @param to   l'arrivée
     */
    default Optional<BodyHit> raycast(Vec3d from, Vec3d to) {
        return Optional.empty();
    }

    /** {@return sa vitesse de rotation dans son monde : axe multiplié par les radians par seconde ; nulle par défaut} */
    default Vec3d angularVelocity() {
        return Vec3d.ZERO;
    }

    /**
     * {@return sa masse en kilogrammes, ce qu'il porte compris ; vide si elle n'est pas connue, et par défaut} Sert aux
     * rebonds et à l'énergie des chocs quand le profil du véhicule ne donne pas de masse. Un corps d'AxionEngine ne la
     * connaît que pendant qu'il est simulé.
     */
    default OptionalDouble mass() {
        return OptionalDouble.empty();
    }

    /** {@return les mètres d'espace parcourus par bloc de monde au dernier tick ; 1 sans échelle, et par défaut} */
    default double distanceFactor() {
        return 1;
    }

    /**
     * Pose, au nom d'une cause, les mètres qu'il parcourt par bloc de monde sur les trois axes, à la place de l'échelle
     * de son monde ; reposer une cause la remplace, et de plusieurs causes la plus petite l'emporte. {@code 1} l'exempte
     * de toute échelle. L'échelle ne vaut pleinement que loin de tout : à moins de {@code near} blocs d'un obstacle ou
     * d'un autre engin il avance à 1, et au-delà de {@code far} à pleine échelle. Sa vitesse ne change pas, seulement
     * les blocs qu'elle lui fait faire ({@link #velocity}). Sans effet par défaut : un corps sans échelle propre.
     *
     * <p>Le moteur s'en sert, sous la cause {@code eriniumspace:altitude}, pour la loi d'altitude d'un astre
     * ({@code environment.altitude.stretch}) : un mod retient un engin à 1 en posant {@code stretch(sa cause, 1, …)}.
     *
     * @param cause          qui la pose
     * @param metresPerBlock les mètres d'un bloc, au moins 1
     * @param near           en blocs, positif ou nul
     * @param far            en blocs, plus que {@code near}
     */
    default void stretch(Id cause, double metresPerBlock, double near, double far) {
    }

    /**
     * Retire l'échelle qu'une cause avait posée ({@link #stretch}) ; sans aucune, il reprend celle de son monde.
     *
     * @param cause celle donnée à {@link #stretch}
     */
    default void unstretch(Id cause) {
    }

    /**
     * Demande que les chunks de sa course soient chargés devant lui pendant ce temps, et qu'il attende ceux qui ne sont
     * pas prêts sans perdre sa vitesse, qu'il soit conduit ou non ; il reste simulé même loin de tout joueur. À redemander
     * avant la fin pour durer : la demande la plus longue l'emporte, et rien n'en est sauvegardé. Le moteur le demande
     * lui-même pour les engins en vol ({@link TrajectoryLoadingRule}) ; un mod peut le faire ailleurs.
     *
     * @param ticks la durée, au moins 1 ; un corps peut la borner (1200 pour celui du moteur)
     * @return {@code true} si c'est accordé ; {@code false} par défaut : un corps qui ne charge pas sa course, ou un
     *     serveur qui le refuse
     */
    default boolean loadAhead(int ticks) {
        return false;
    }

    /** Retire la demande de {@link #loadAhead}. Sans effet sans demande, et par défaut. */
    default void stopLoadingAhead() {
    }

    /**
     * {@return {@code true} si ce qui le simule charge déjà sa course sans qu'on le demande, comme AxionEngine pour un
     * véhicule qu'un joueur conduit ; {@code false} par défaut}
     */
    default boolean loadsOwnPath() {
        return false;
    }

    /**
     * {@return {@code true} s'il touche le sol ; {@code false} par défaut} C'est ce qui fait les décollages et les
     * atterrissages ({@code TakeoffEvent}, {@code LandingEvent}) : un corps de mod qui ne le dit pas n'en a jamais.
     */
    default boolean grounded() {
        return false;
    }

    /**
     * Impose ses vitesses.
     *
     * @param velocity        dans son monde, en mètres par seconde réelle
     * @param angularVelocity axe multiplié par les radians par seconde
     */
    void setMotion(Vec3d velocity, Vec3d angularVelocity);

    /**
     * Le déplace dans son monde avec ce qui lui est attaché ({@link #links}) ; ceux qui sont dessus le suivent. Sa
     * place ({@link #location}) est la nouvelle dès le retour.
     *
     * @param at         la place voulue, dans le monde où il est
     * @param keepMotion s'il garde ses vitesses
     * @throws IllegalArgumentException si la place est d'un autre monde
     */
    void moveTo(WorldPos at, boolean keepMotion);

    /**
     * {@return ceux qu'il porte sans qu'ils soient assis : debout sur lui, ils le suivent quand il est déplacé ; aucun
     * par défaut} Le moteur s'en sert pour qu'une région qui retient les joueurs ne les rappelle pas après un
     * déplacement.
     */
    default Collection<Entity> carried() {
        return List.of();
    }

    /**
     * {@return {@code true} si {@link #changeWorld} peut aboutir pour ce monde et cette place, {@code false} par défaut}
     * Le moteur le demande <strong>avant</strong> de toucher à quoi que ce soit : tant que la réponse est non, personne
     * n'est fait descendre de son siège, aucune attache n'est défaite, aucun événement n'est publié, et le passage est
     * refusé sans bruit. Un corps qui redéfinit {@link #changeWorld} répond donc oui ici. Un corps qui ne dure pas
     * ({@link VesselBodyProvider#persistent} faux) n'a pas besoin de répondre oui : le moteur le retire et le redemande à
     * son fournisseur dans le monde d'arrivée.
     *
     * @param to le monde d'arrivée
     * @param at la place voulue, dans ce monde
     */
    default boolean canChangeWorld(ServerLevel to, WorldPos at) {
        return false;
    }

    /**
     * {@return le corps arrivé dans l'autre monde, occupants compris ; vide si c'est refusé, le corps étant alors
     * inchangé} L'objet rendu remplace celui-ci, qui n'est plus valable. Refusé par défaut. Appelé seulement quand
     * {@link #canChangeWorld} a dit oui ; si malgré tout il refuse (un autre mod annule le changement de monde), le
     * moteur rend à l'engin ses occupants, ses vitesses et ses attaches.
     *
     * @param to le monde d'arrivée
     * @param at la place voulue, dans ce monde ; son orientation est celle de l'engin à cet instant, éventuellement
     *           remise à plat par le moteur
     */
    default Optional<PilotableBody> changeWorld(ServerLevel to, WorldPos at) {
        return Optional.empty();
    }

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

    /** {@return ses sièges ; aucun par défaut, ni tant qu'il n'est pas prêt ({@link #ready})} */
    default List<BodySeat> seats() {
        return List.of();
    }

    /**
     * {@return l'UUID de qui est assis là ; vide par défaut}
     *
     * @param seat le nom d'un des {@link #seats}
     */
    default Optional<UUID> occupant(String seat) {
        return Optional.empty();
    }

    /**
     * {@return {@code true} si l'entité y est assise après l'appel ; {@code false} par défaut} Les règles des sièges
     * s'appliquent : voir {@link VesselType#mayBoard}.
     *
     * @param seat   le nom d'un des {@link #seats}
     * @param entity l'entité
     */
    default boolean sit(String seat, Entity entity) {
        return false;
    }

    /**
     * La fait se lever, quoi qu'en disent les règles. Sans effet si elle n'est assise à aucun de ses sièges, et par
     * défaut.
     *
     * @param entity l'entité
     */
    default void unseat(Entity entity) {
    }

    /** {@return ses réserves d'énergie, vide s'il n'en dit rien, comme par défaut} */
    default Optional<EnergyReading> energy() {
        return Optional.empty();
    }

    /**
     * Verse dans une réserve, comme une pompe : rien d'un autre type que le sien, jamais plus que sa place, ni plus vite
     * que ce qu'elle accepte.
     *
     * @param store   le nom d'une réserve de {@link #energy}
     * @param carrier ce qu'on verse ({@code "axion:diesel"} par exemple), vide pour une réserve sans type
     * @param amount  la quantité, positive ou nulle, dans l'unité du corps
     * @return ce qui est entré ; 0 si la réserve n'existe pas, et par défaut
     * @throws IllegalArgumentException si la quantité est négative ou n'est pas finie
     */
    default double fillEnergy(String store, String carrier, double amount) {
        return 0;
    }

    /**
     * Pose le contenu d'une réserve, quel qu'en soit le type, ramené à sa capacité : ce qu'un mod rend à un corps neuf.
     *
     * @param store  le nom d'une réserve de {@link #energy}
     * @param amount le contenu, positif ou nul
     * @return {@code true} si la réserve existe ; {@code false} par défaut
     * @throws IllegalArgumentException si la quantité est négative ou n'est pas finie
     */
    default boolean setEnergy(String store, double amount) {
        return false;
    }

    /**
     * {@return le résultat de l'amarrage de cette prise à une prise de l'autre corps, dans le même monde ;
     * {@link DockResult#REFUSED} par défaut} L'autre corps peut venir d'un autre fournisseur : une implémentation le
     * reconnaît par {@link VesselBody#key}, jamais par sa classe.
     *
     * @param socket      une prise de ce corps
     * @param other       l'autre corps
     * @param otherSocket une prise de l'autre
     */
    default DockResult dock(String socket, VesselBody other, String otherSocket) {
        return DockResult.REFUSED;
    }

    /**
     * {@return {@code true} si cette prise est maintenant ancrée à ce bloc du monde du corps ; {@code false} par défaut}
     * Le moteur s'en sert pour refaire un ancrage qu'il avait défait pour un changement de monde qui n'a pas eu lieu.
     *
     * @param socket une prise de ce corps
     * @param block  le bloc
     */
    default boolean anchor(String socket, net.minecraft.core.BlockPos block) {
        return false;
    }

    /**
     * Détache ce qui tient à cette prise.
     *
     * @param socket une prise de ce corps
     * @return {@code true} si quelque chose y tenait et ne tient plus ; {@code false} par défaut
     */
    default boolean undock(String socket) {
        return false;
    }

    /** {@return ce qui tient à ses prises ; rien par défaut} */
    default List<BodyLink> links() {
        return List.of();
    }
}
