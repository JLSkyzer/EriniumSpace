package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Objects;
import java.util.function.Function;
import net.minecraftforge.eventbus.api.Cancelable;

/**
 * Un véhicule va partir, ou changer de destination. Un mod peut y remplacer le planificateur du trajet : ajouter un
 * moteur au véhicule d'un autre mod.
 *
 * <p>Le trajet n'est calculé que quand quelqu'un le lit ({@link #plan}, {@link #duration}), et après l'événement sinon.
 * Remplacer le planificateur se fait donc avec une priorité haute, avant que les autres lisent la durée : ainsi un
 * planificateur qui refuse ce trajet n'est pas interrogé, et les bonus de durée s'appliquent au bon trajet.
 */
@Cancelable
public class VesselDepartEvent extends VesselEvent {

    private final Destination to;
    private final Function<Id, TrajectoryPlanner.Plan> planning;
    private Id planner;
    private TrajectoryPlanner.Plan plan;

    /**
     * Construit par le moteur.
     *
     * @param vessel   le véhicule, encore dans son état de départ
     * @param to       la destination
     * @param planner  le planificateur que son type désigne
     * @param planning calcule le trajet avec le planificateur donné
     */
    public VesselDepartEvent(Vessel vessel, Destination to, Id planner,
            Function<Id, TrajectoryPlanner.Plan> planning) {
        super(vessel);
        this.to = Objects.requireNonNull(to, "to");
        this.planner = Objects.requireNonNull(planner, "planner");
        this.planning = Objects.requireNonNull(planning, "planning");
    }

    /** {@return la destination} */
    public Destination to() {
        return to;
    }

    /** {@return le planificateur qui calculera le trajet} */
    public Id planner() {
        return planner;
    }

    /**
     * Fait calculer le trajet par un autre planificateur. Ce qui avait été calculé ou changé est oublié.
     *
     * @param value un planificateur déclaré
     */
    public void setPlanner(Id value) {
        planner = Objects.requireNonNull(value, "planner");
        plan = null;
    }

    /**
     * {@return le trajet, calculé au premier appel}
     *
     * @throws IllegalArgumentException                        si le planificateur n'est pas déclaré
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException s'il ne peut pas faire ce trajet
     */
    public TrajectoryPlanner.Plan plan() {
        if (plan == null) {
            plan = Objects.requireNonNull(planning.apply(planner), "plan");
        }
        return plan;
    }

    /** {@return la durée du trajet en secondes d'univers} */
    public double duration() {
        return plan().duration();
    }

    /**
     * Change la durée du trajet : panne, bonus, consommable.
     *
     * @param seconds la durée en secondes d'univers
     * @throws IllegalArgumentException si elle est négative ou infinie
     */
    public void setDuration(double seconds) {
        plan = new TrajectoryPlanner.Plan(seconds, plan().params());
    }
}
