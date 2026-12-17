package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;

/** Sait donner un corps à certains véhicules. Appelé depuis le fil du serveur. */
public interface VesselBodyProvider {

    /** {@return son identifiant} */
    Id id();

    /**
     * {@return un corps pour ce véhicule dans ce monde, vide s'il n'est pas de son ressort}
     *
     * @param vessel le véhicule
     * @param level  le monde où il doit apparaître
     */
    Optional<VesselBody> embody(Vessel vessel, ServerLevel level);
}
