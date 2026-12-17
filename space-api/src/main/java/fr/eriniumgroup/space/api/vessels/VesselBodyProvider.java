package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Optional;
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
 * ne demande que {@link #find} : jamais un second corps. S'il est détruit, le véhicule devient une épave
 * ({@link Vessel#wrecked}) jusqu'à {@code VesselService.repair}. Les fournisseurs des mods sont essayés avant celui du
 * moteur.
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
     * {@return le corps déjà fait de ce véhicule, s'il est chargé dans ce monde} Appelé seulement pour un fournisseur
     * persistant ; vide ne veut pas dire détruit. {@link Vessel#bodyKey} rend ce que le corps avait dit de lui.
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
}
