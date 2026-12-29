package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Objects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Le moteur demande si un joueur peut envoyer un véhicule en un lieu : l'annuler l'interdit, quel que soit le lieu, ceux
 * du moteur compris. Publié après les règles du véhicule et du type de lieu, par {@code VesselService.mayTravel} : à
 * chaque lieu proposé sur une carte comme au départ. Un écouteur ne change donc rien au monde. Les opérateurs ne sont
 * pas demandés.
 */
@Cancelable
public class TravelPermissionEvent extends Event {

    private final ServerPlayer player;
    private final Vessel vessel;
    private final Destination destination;

    /**
     * Construit par le moteur.
     *
     * @param player      le joueur
     * @param vessel      le véhicule
     * @param destination le lieu
     */
    public TravelPermissionEvent(ServerPlayer player, Vessel vessel, Destination destination) {
        this.player = Objects.requireNonNull(player, "player");
        this.vessel = Objects.requireNonNull(vessel, "vessel");
        this.destination = Objects.requireNonNull(destination, "destination");
    }

    /** {@return le joueur} */
    public ServerPlayer player() {
        return player;
    }

    /** {@return le véhicule} */
    public Vessel vessel() {
        return vessel;
    }

    /** {@return le lieu demandé} */
    public Destination destination() {
        return destination;
    }
}
