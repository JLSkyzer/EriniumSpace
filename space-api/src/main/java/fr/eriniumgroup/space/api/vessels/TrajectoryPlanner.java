package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Combien de temps dure un trajet et où se trouve le véhicule pendant ce temps : propulsion, saut, voile solaire.
 * S'enregistre par {@code RegisterSpaceEvent.trajectoryPlanner}, sur le serveur et le client ; un type de véhicule
 * désigne le sien par son identifiant, et un autre mod peut le remplacer à un départ ({@code VesselDepartEvent}).
 *
 * <p>Le travail est coupé en deux. {@link #plan} s'exécute sur le serveur, au départ, avec tout le véhicule sous la
 * main : ce qu'il retient s'écrit dans {@link VesselState.Travelling}. {@link #position} ne reçoit que cet
 * enregistrement et l'univers : <strong>le serveur et le client la calculent de même</strong>.
 */
public interface TrajectoryPlanner {
    /** Le planificateur du moteur, départ et arrivée en douceur ; il n'est pas à déclarer. */
    Id DIRECT = new Id("eriniumspace", "direct");

    /**
     * Un trajet calculé.
     *
     * @param duration la durée en secondes d'univers
     * @param params   ce que {@link #position} a besoin de relire, en JSON ; envoyé à tout client qui voit le trajet
     */
    record Plan(double duration, String params) {

        /**
         * Vérifie la durée.
         *
         * @param duration la durée en secondes d'univers
         * @param params   ce que {@code position} a besoin de relire, en JSON
         * @throws IllegalArgumentException si la durée est négative ou infinie
         */
        public Plan {
            Objects.requireNonNull(params, "params");
            if (!(duration >= 0) || !Double.isFinite(duration)) {
                throw new IllegalArgumentException("invalid duration " + duration);
            }
        }

        /**
         * {@return un trajet sans paramètres}
         *
         * @param duration la durée en secondes d'univers
         */
        public static Plan of(double duration) {
            return new Plan(duration, "{}");
        }
    }

    /** {@return l'identifiant sous lequel les trajets le désignent, sauvegardes comprises} */
    Id id();

    /** {@return la version actuelle de la forme des paramètres ; à augmenter quand elle change} */
    default int version() {
        return 0;
    }

    /**
     * {@return les paramètres d'un trajet convertis à la version actuelle} Si la méthode lève, ils sont gardés tels
     * quels. Des paramètres d'une version plus récente que {@link #version()} ne sont ni convertis ni réécrits. Dans les
     * deux cas, comme quand le planificateur manque, le véhicule n'a pas de position mais arrive à l'heure prévue.
     *
     * @param params      les paramètres lus
     * @param fromVersion la version sous laquelle ils ont été écrits
     */
    default String upgrade(String params, int fromVersion) {
        return params;
    }

    /**
     * {@return la durée la plus courte d'un trajet de ce véhicule, en secondes d'univers ; vide : celle du serveur,
     * {@code travel.minimumSeconds}} Zéro pour un saut : le véhicule arrive au tick suivant. Fil du serveur.
     *
     * @param vessel le véhicule
     */
    default OptionalDouble minimumDuration(Vessel vessel) {
        return OptionalDouble.empty();
    }

    /**
     * {@return le trajet : sa durée et ce qu'il faut retenir} Fil du serveur. Ne change rien : le moteur l'appelle aussi
     * pour annoncer une durée sur une carte. Le moteur ramène la durée au minimum, {@link #minimumDuration}.
     *
     * @param vessel  le véhicule, avec ses données, ses attaches et son équipage
     * @param from    sa pose au départ
     * @param to      la destination
     * @param context l'univers au moment du départ ; {@code context.at(t)} pour viser une cible qui bouge
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si ce véhicule ne peut pas faire ce trajet
     */
    Plan plan(Vessel vessel, Pose from, Destination to, MotionContext context);

    /**
     * {@return la pose à un instant du trajet} Appelée sur le serveur comme sur le client, depuis n'importe quel fil,
     * plusieurs à la fois : la réponse ne dépend que des paramètres, sans état modifiable partagé.
     *
     * <p>Un client ne connaît que ce qui lui est visible : une cible qu'il ne voit pas n'a pas de pose chez lui. Un
     * planificateur qui doit s'en passer écrit ce qu'il lui faut dans {@link Plan#params()}.
     *
     * <p>Par défaut : départ et arrivée en douceur vers l'endroit où la cible sera à l'arrivée. Vers un autre système
     * ou une cible inconnue, le véhicule reste à son point de départ jusqu'à l'arrivée.
     *
     * @param leg     le trajet en cours, paramètres à la version actuelle
     * @param time    l'instant demandé, en secondes d'univers
     * @param context l'univers à cet instant
     */
    default Pose position(VesselState.Travelling leg, double time, MotionContext context) {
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
