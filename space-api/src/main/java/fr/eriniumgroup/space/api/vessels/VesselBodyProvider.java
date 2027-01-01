package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/**
 * Sait donner un corps à certains véhicules. Appelé depuis le fil du serveur.
 *
 * <p><strong>Seul le moteur appelle {@link #embody}</strong>, et seulement pour un véhicule dans l'état {@code Landed}
 * qui n'a pas de corps : quand il entre dans cet état (entrée d'atmosphère, {@code VesselService.land}, création dans un
 * monde) et que le chunk de sa place est actif, ou quand ce chunk le devient ensuite, redémarrage compris. Il appelle
 * {@code VesselBody.release} quand le véhicule quitte le monde ou est retiré. Un mod retrouve le corps par
 * {@code VesselService.bodyOf}.
 *
 * <p><strong>Corps qui dure.</strong> Un corps d'un fournisseur {@link #persistent() persistant} porte un état qui ne
 * se recrée pas. Le moteur ne le retire ({@code release}) que quand le véhicule est retiré, et tant qu'il est noté il
 * ne demande que {@link #find} : jamais un second corps. Un corps qu'on ne retrouve pas n'est pas tenu pour détruit :
 * le véhicule est dit sans corps ({@link Vessel#bodyMissing}) et {@link #find} est redemandé. Un véhicule ne devient une
 * épave ({@link Vessel#wrecked}) que sur une perte explicite : le fournisseur d'un mod appelle
 * {@code VesselService.bodyDestroyed} quand son corps est détruit, avec la clé de ce corps. Perdu autrement
 * ({@code VesselService.wreck}, des composants vitaux sans points), le véhicule laisse son corps dans le monde, et {@link #find}
 * est demandé pour savoir où il est et le reprendre à la réparation. La fiche de l'épave retirée, le moteur retient encore la
 * place de ce corps, pour n'y mettre personne dans la zone de vol, jusqu'à ce que {@code bodyDestroyed} le dise détruit ou qu'un
 * véhicule l'ait de nouveau. Les fournisseurs des mods sont essayés avant celui du moteur.
 */
public interface VesselBodyProvider {

    /** {@return son identifiant} */
    Id id();

    /**
     * {@return un corps pour ce véhicule à cette place, vide s'il n'est pas de son ressort}
     *
     * @param vessel le véhicule
     * @param level  le monde où il doit apparaître, celui de {@code at}
     * @param at     sa place et son orientation
     */
    Optional<VesselBody> embody(Vessel vessel, ServerLevel level, WorldPos at);

    /**
     * {@return {@code true} si ses corps durent : le moteur les retrouve au lieu de les retirer et de les refaire}
     * {@code false} par défaut.
     */
    default boolean persistent() {
        return false;
    }

    /**
     * {@return le rang de ce fournisseur : le plus haut est demandé d'abord} Celui du moteur (AxionEngine) est au rang 0
     * et passe après ceux des mods du même rang ; un rang négatif ne sert que là où le moteur ne fait rien. Entre mods
     * du même rang, l'ordre des déclarations. Demandé une fois par tick au plus.
     */
    default int priority() {
        return 0;
    }

    /**
     * {@return vrai si ses corps emmènent leur équipage en trajet} Un corps qui dure le fait déjà. Un corps qui ne dure
     * pas est d'ordinaire retiré au départ : avec ceci, il part dans la zone de vol, où il passe
     * ({@code changeWorld}) ou y est redemandé par {@link #embodyInFlight}, y est tenu immobile le temps du trajet, et
     * ses occupants avec lui. Il est redemandé de même après un redémarrage en cours de trajet.
     */
    default boolean travelsWithCrew() {
        return false;
    }

    /**
     * {@return le corps déjà fait de ce véhicule, s'il est chargé} Appelé seulement pour un fournisseur persistant, tous les
     * {@code vessels.watchTicks} ticks tant que le corps n'est pas là, et pour une épave tant qu'elle en est une ; vide ne veut
     * pas dire détruit. {@link Vessel#bodyKey} rend ce que le corps avait dit de lui. Un corps mené dans un autre monde peut être
     * rendu aussi : le véhicule l'y suit.
     *
     * @param vessel le véhicule
     * @param level  le monde de sa dernière place connue
     */
    default Optional<VesselBody> find(Vessel vessel, ServerLevel level) {
        return Optional.empty();
    }

    /**
     * {@return un corps pour ce véhicule qui apparaît en vol, dans la zone de vol ; vide s'il n'est pas de son ressort}
     *
     * @param vessel le véhicule
     * @param level  le monde de la zone de vol
     * @param at     sa place et son orientation
     */
    default Optional<PilotableBody> embodyInFlight(Vessel vessel, ServerLevel level, WorldPos at) {
        return Optional.empty();
    }

    /**
     * Le véhicule d'un corps persistant de ce fournisseur est retiré. Appelé que le corps soit chargé ou non, après son
     * {@code release} quand il l'est : un fournisseur qui garde quelque chose hors du monde, ou un corps déchargé, s'en
     * débarrasse ici ou à son retour. Pas appelé pour une épave : le corps qu'elle a laissé n'est plus à elle, et reste. Ni si
     * un autre véhicule a ce corps (la même clé, ou le même objet) : il est à lui, et reste aussi. Ce qu'on gardait hors du monde
     * pour le véhicule retiré, on s'en défait alors sur {@code VesselRemoveEvent}, publié avant chaque retrait, et qu'un autre mod
     * peut encore annuler.
     *
     * @param vessel le véhicule tel qu'il était ; {@link Vessel#bodyKey} rend ce que son corps avait dit de lui
     */
    default void removed(Vessel vessel) {
    }

    /**
     * Ce corps, qu'on ne retrouvait pas, n'est plus celui du véhicule : {@code VesselService.repair} en redemande un neuf. S'il
     * reparaît, l'immobiliser, ne pas le détruire : il peut encore porter quelque chose. Il le reste jusqu'à {@link #freed}, ou
     * jusqu'à ce qu'un véhicule le prenne.
     *
     * @param vessel le véhicule
     * @param key    ce que l'ancien corps avait dit de lui
     */
    default void replaced(Vessel vessel, UUID key) {
    }

    /**
     * Ce corps, que plus aucun véhicule ne mène, est libéré ({@link VesselService#freeBody}) : ne plus l'immobiliser, maintenant
     * s'il est là, et à son retour sinon, redémarrage compris. Appelé une fois les écritures acquises.
     *
     * <p>Le moteur ne retient pas qui a donné un corps, et ne reconnaît pas un engin d'AxionEngine qui n'est pas chargé : il le
     * dit à tous les fournisseurs des mods, pour tout corps libéré. <strong>Une clé qu'on ne connaît pas : ne rien faire.</strong>
     *
     * @param key   ce que ce corps avait dit de lui ; s'il n'en disait rien, l'identifiant du véhicule qui l'avait
     * @param world le monde où il a été vu pour la dernière fois
     */
    default void freed(UUID key, Id world) {
    }

    /**
     * {@return vrai si ce corps, que plus aucun véhicule ne mène, est là en ce moment, dans ce monde} {@code false} par défaut,
     * et pour une clé qu'on ne connaît pas. C'est ce que dit {@link LeftBody#loaded} du corps d'un mod, et ce qui empêche
     * {@link VesselService#forgetBody} d'oublier un corps qui est là : lui seul peut le dire, le moteur ne suit plus ce corps.
     * Demandé à tous les fournisseurs des mods, pour chaque corps de {@link VesselService#leftBodies} que le moteur ne voit pas.
     *
     * @param key   ce que ce corps avait dit de lui ; s'il n'en disait rien, l'identifiant du véhicule qui l'avait
     * @param level le monde où il a été vu pour la dernière fois
     */
    default boolean loaded(UUID key, ServerLevel level) {
        return false;
    }
}
