package fr.eriniumgroup.space.core.fleet;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * La note d'un engin en train de changer de monde, écrite avant la copie : arrêté au milieu, on sait ce que le véhicule
 * devait devenir, ce qu'il était, et où chercher son engin. Elle reste écrite après le passage tant que les deux mondes
 * n'ont pas été sauvegardés : un arrêt brutal entre-temps laisse l'engin dans un monde et la flotte dans l'autre, et la
 * note dit alors comment les remettre d'accord.
 *
 * @param departure l'état du véhicule avant le passage
 * @param arrival   l'état du véhicule une fois arrivé
 * @param from      la dimension de départ de l'engin
 * @param at        la place d'arrivée
 * @param seats     qui était assis où
 */
public record Passage(VesselState departure, VesselState arrival, Id from, WorldPos at, Map<UUID, String> seats) {

    public Passage {
        Objects.requireNonNull(departure, "departure");
        Objects.requireNonNull(arrival, "arrival");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(at, "at");
        seats = Map.copyOf(seats);
    }
}
