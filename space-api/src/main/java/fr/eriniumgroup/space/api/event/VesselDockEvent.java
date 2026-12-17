package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;

/** Deux véhicules vont s'amarrer. {@link #vessel()} est celui qui le demande. */
@Cancelable
public class VesselDockEvent extends VesselEvent {

    private final String socket;
    private final Vessel other;
    private final String otherSocket;

    /**
     * Construit par le moteur.
     *
     * @param vessel      le véhicule qui demande
     * @param socket      sa prise
     * @param other       l'autre véhicule
     * @param otherSocket la prise de l'autre
     */
    public VesselDockEvent(Vessel vessel, String socket, Vessel other, String otherSocket) {
        super(vessel);
        this.socket = Objects.requireNonNull(socket, "socket");
        this.other = Objects.requireNonNull(other, "other");
        this.otherSocket = Objects.requireNonNull(otherSocket, "otherSocket");
    }

    /** {@return la prise de {@link #vessel()}} */
    public String socket() {
        return socket;
    }

    /** {@return l'autre véhicule} */
    public Vessel other() {
        return other;
    }

    /** {@return la prise de l'autre véhicule} */
    public String otherSocket() {
        return otherSocket;
    }
}
