package fr.eriniumgroup.space.core.fleet;

import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * La note d'un engin en train de changer de monde, écrite avant la copie : arrêté au milieu, on sait ce que le véhicule
 * devait devenir et où chercher son engin.
 *
 * @param arrival l'état du véhicule une fois arrivé
 * @param at      la place d'arrivée
 * @param seats   qui était assis où
 */
public record Passage(VesselState arrival, WorldPos at, Map<UUID, String> seats) {

    public Passage {
        Objects.requireNonNull(arrival, "arrival");
        Objects.requireNonNull(at, "at");
        seats = Map.copyOf(seats);
    }
}
