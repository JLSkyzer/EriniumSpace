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
}
