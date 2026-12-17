package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.BodyCause;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import java.util.Objects;

/**
 * Un corps vient d'être attaché à un véhicule et répond à tout ({@link VesselBody#ready}) : créé, retrouvé ou refait.
 * Publié au plus tard au tick où le corps est prêt ; le moment où un mod lui rend carburant, chargement ou commandes.
 */
public class VesselBodyAttachedEvent extends VesselEvent {

    private final VesselBody body;
    private final BodyCause cause;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule
     * @param body   son corps
     * @param cause  d'où il vient
     */
    public VesselBodyAttachedEvent(Vessel vessel, VesselBody body, BodyCause cause) {
        super(vessel);
        this.body = Objects.requireNonNull(body, "body");
        this.cause = Objects.requireNonNull(cause, "cause");
    }

    /** {@return le corps} */
    public VesselBody body() {
        return body;
    }

    /** {@return d'où il vient} */
    public BodyCause cause() {
        return cause;
    }
}
