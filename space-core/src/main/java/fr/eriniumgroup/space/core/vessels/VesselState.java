package fr.eriniumgroup.space.core.vessels;

import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Objects;
import java.util.Optional;

/** Ce que fait un véhicule. */
public sealed interface VesselState {

    /**
     * À l'arrêt en un lieu.
     *
     * @param at le lieu
     */
    record Parked(Destination at) implements VesselState {
        /**
         * Refuse un lieu nul.
         *
         * @param at le lieu
         */
        public Parked {
            Objects.requireNonNull(at, "at");
        }
    }

    /**
     * En trajet. Sa position à tout instant est donnée par le planificateur de son type : le trajet continue sans joueur
     * et après un redémarrage.
     *
     * @param from      le lieu quitté, vide s'il est parti d'ailleurs que d'un lieu (libre, piloté, détourné)
     * @param to        la destination
     * @param departure l'instant du départ, en secondes d'univers
     * @param arrival   l'instant prévu d'arrivée
     * @param start     la pose au départ
     */
    record Travelling(Optional<Destination> from, Destination to, double departure, double arrival, Pose start)
            implements VesselState {
        /**
         * Vérifie l'ordre des instants.
         *
         * @param from      le lieu quitté, vide s'il est parti d'ailleurs que d'un lieu (libre, piloté, détourné)
         * @param to        la destination
         * @param departure l'instant du départ, en secondes d'univers
         * @param arrival   l'instant prévu d'arrivée
         * @param start     la pose au départ
         * @throws IllegalArgumentException si l'arrivée précède le départ ou si un instant n'est pas fini
         */
        public Travelling {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(start, "start");
            if (!(arrival >= departure) || !Double.isFinite(arrival) || !Double.isFinite(departure)) {
                throw new IllegalArgumentException("a leg cannot arrive before it departs");
            }
        }

        /**
         * {@return la part du temps de trajet écoulée, de 0 à 1}
         *
         * @param time l'instant en secondes d'univers
         */
        public double progress(double time) {
            if (time >= arrival) {
                return 1;
            }
            return time <= departure ? 0 : (time - departure) / (arrival - departure);
        }
    }

    /**
     * Abandonné à un mouvement : en orbite, en dérive.
     *
     * @param anchor sa place calculée
     */
    record Free(Anchor anchor) implements VesselState {
        /**
         * Refuse un ancrage nul.
         *
         * @param anchor sa place calculée
         */
        public Free {
            Objects.requireNonNull(anchor, "anchor");
        }
    }

    /**
     * Mené par un mod ou un moteur physique : la pose est celle qu'on lui donne, tenue en mémoire et sauvegardée de loin
     * en loin.
     *
     * @param pose la dernière pose donnée
     */
    record Driven(Pose pose) implements VesselState {
        /**
         * Refuse une pose nulle.
         *
         * @param pose la dernière pose donnée
         */
        public Driven {
            Objects.requireNonNull(pose, "pose");
        }
    }
}
