package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;
import java.util.UUID;

/** Un amarrage vient d'être défait à la demande d'un mod. */
public class VesselUndockEvent extends VesselEvent {

    private final String socket;
    private final UUID other;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule qui l'a demandé
     * @param socket sa prise, désormais libre
     * @param other  le véhicule qui y tenait
     */
    public VesselUndockEvent(Vessel vessel, String socket, UUID other) {
        super(vessel);
        this.socket = Objects.requireNonNull(socket, "socket");
        this.other = Objects.requireNonNull(other, "other");
    }

    /** {@return la prise de {@link #vessel()}} */
    public String socket() {
        return socket;
    }

    /** {@return le véhicule qui y tenait} */
    public UUID other() {
        return other;
    }
}
