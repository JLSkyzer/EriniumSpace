package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.Optional;

/**
 * Combien de temps dure un trajet et où se trouve le véhicule pendant ce temps : propulsion, saut, voile solaire.
 * Appelé depuis le fil du serveur.
 */
public interface TrajectoryPlanner {

    /**
     * {@return la durée du trajet en secondes d'univers} Le moteur la ramène au minimum configuré.
     *
     * @param vessel  le véhicule, avec ses données et son équipage
     * @param from    sa pose au départ
     * @param to      la destination
     * @param context l'univers au moment du départ ; {@code context.at(t)} pour viser une cible qui bouge
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si ce véhicule ne peut pas faire ce trajet
     */
    double duration(Vessel vessel, Pose from, Destination to, MotionContext context);

    /**
     * {@return la pose à un instant du trajet} Par défaut : départ et arrivée en douceur vers l'endroit où la cible
     * sera à l'arrivée. Vers un autre système, le véhicule reste à son point de départ jusqu'à l'arrivée.
     *
     * @param vessel  le véhicule
     * @param leg     le trajet en cours
     * @param time    l'instant demandé, en secondes d'univers
     * @param context l'univers à cet instant
     */
    default Pose position(Vessel vessel, VesselState.Travelling leg, double time, MotionContext context) {
        Pose start = leg.start();
        Optional<Pose> end = context.at(leg.arrival()).poseOf(leg.to());
        double progress = leg.progress(time);
        if (end.isEmpty()) {
            return start;
        }
        if (!end.get().position().system().equals(start.position().system())) {
            return progress < 1 ? start : end.get();
        }
        return start.towards(end.get(), progress * progress * (3 - 2 * progress));
    }
}
