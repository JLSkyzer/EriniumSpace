package fr.eriniumgroup.space.api.layouts;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.flight.FlightGroups;
import fr.eriniumgroup.space.core.flight.FlightZone;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Qui partage une case de la zone de vol, et où : le rangement d'un mod, à la place de celui du moteur
 * ({@link FlightGroups#arrange}, qui reste appelable). Déclaré par {@code RegisterSpaceEvent.flightArrangement}, choisi
 * par la zone ({@code arrangement}). Appelé à chaque tick, sur le fil du serveur.
 */
@FunctionalInterface
public interface FlightArrangement {

    /**
     * {@return la nouvelle place, en blocs de la zone, de ceux qui doivent bouger} Seuls ceux dont {@code movable} est
     * vrai sont déplacés ; une place qui n'est pas finie est ignorée. Une erreur ne déplace personne ce tick.
     *
     * @param zone   la zone
     * @param units  tous les véhicules qui y volent ; ceux qui sont attachés n'en font qu'un
     * @param limits les distances de la zone, ou du serveur
     */
    Map<UUID, Vec3d> arrange(FlightZone zone, List<FlightGroups.Unit> units, FlightGroups.Limits limits);
}
