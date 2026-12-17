package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;

/** Un véhicule va partir, ou changer de destination. */
@Cancelable
public class VesselDepartEvent extends VesselEvent {

    private final Destination to;
    private double duration;

    /**
     * Construit par le moteur.
     *
     * @param vessel   le véhicule, encore dans son état de départ
     * @param to       la destination
     * @param duration la durée calculée, en secondes d'univers
     */
    public VesselDepartEvent(Vessel vessel, Destination to, double duration) {
        super(vessel);
        this.to = Objects.requireNonNull(to, "to");
        this.duration = duration;
    }

    /** {@return la destination} */
    public Destination to() {
        return to;
    }

    /** {@return la durée du trajet en secondes d'univers} */
    public double duration() {
        return duration;
    }

    /**
     * Change la durée du trajet : panne, bonus, consommable.
     *
     * @param seconds la durée en secondes d'univers
     * @throws IllegalArgumentException si elle est négative ou infinie
     */
    public void setDuration(double seconds) {
        if (!(seconds >= 0) || !Double.isFinite(seconds)) {
            throw new IllegalArgumentException("invalid duration " + seconds);
        }
        duration = seconds;
    }
}
