package fr.eriniumgroup.space.core.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import java.util.Optional;

/**
 * Ce que fait un véhicule.
 *
 * <p><strong>Des états peuvent être ajoutés.</strong> Un {@code switch} ou une suite de {@code instanceof} d'un mod
 * garde donc une branche pour ce qu'il ne connaît pas.
 */
public sealed interface VesselState {

    /**
     * À l'arrêt en un lieu de l'espace, sans être dans un monde.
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
     * Dans le monde d'une surface, à une place précise : posé au sol ou en vol dans son ciel. Tant que le véhicule a un
     * corps, le moteur tient cette place d'après lui.
     *
     * @param body    l'astre
     * @param surface la surface
     * @param at      la place dans le monde, dans la dimension de la surface
     */
    record Landed(Id body, Id surface, WorldPos at) implements VesselState {
        /**
         * Refuse les valeurs nulles.
         *
         * @param body    l'astre
         * @param surface la surface
         * @param at      la place dans le monde
         */
        public Landed {
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(surface, "surface");
            Objects.requireNonNull(at, "at");
        }
    }

    /**
     * En trajet. La position à tout instant est donnée par le planificateur nommé, à partir de ce seul enregistrement :
     * le serveur et le client la calculent de même, le trajet continue sans joueur et après un redémarrage.
     *
     * @param from      le lieu quitté, vide s'il est parti d'ailleurs que d'un lieu (libre, piloté, détourné)
     * @param to        la destination
     * @param departure l'instant du départ, en secondes d'univers
     * @param arrival   l'instant prévu d'arrivée
     * @param start     la pose au départ
     * @param planner   le planificateur de trajet qui l'a calculé
     * @param params    ce qu'il a retenu, en JSON ; visible de tout client qui voit cet état
     * @param version   la version de la forme de {@code params}
     */
    record Travelling(Optional<Destination> from, Destination to, double departure, double arrival, Pose start,
            Id planner, String params, int version) implements VesselState {
        /**
         * Vérifie l'ordre des instants.
         *
         * @param from      le lieu quitté, vide s'il est parti d'ailleurs que d'un lieu (libre, piloté, détourné)
         * @param to        la destination
         * @param departure l'instant du départ, en secondes d'univers
         * @param arrival   l'instant prévu d'arrivée
         * @param start     la pose au départ
         * @param planner   le planificateur de trajet qui l'a calculé
         * @param params    ce qu'il a retenu, en JSON
         * @param version   la version de la forme de {@code params}
         * @throws IllegalArgumentException si l'arrivée précède le départ, si un instant n'est pas fini ou si la
         *                                  version est négative
         */
        public Travelling {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(planner, "planner");
            Objects.requireNonNull(params, "params");
            if (!(arrival >= departure) || !Double.isFinite(arrival) || !Double.isFinite(departure)) {
                throw new IllegalArgumentException("a leg cannot arrive before it departs");
            }
            if (version < 0) {
                throw new IllegalArgumentException("invalid planner version " + version);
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
     * En vol dans l'espace avec son corps : sa place dans l'espace se compte depuis ce qu'il survole, son corps est dans
     * le monde de la zone de vol de son système. Le moteur tient cet état d'après le corps.
     *
     * @param around      ce depuis quoi {@code offset} est compté
     * @param offset      mètres d'espace depuis {@code around}
     * @param orientation l'orientation du véhicule
     * @param velocity    vitesse en mètres d'espace par seconde réelle, par rapport à {@code around}
     * @param at          sa place dans la zone de vol
     */
    record Flying(Ref around, Vec3d offset, Quat orientation, Vec3d velocity, WorldPos at) implements VesselState {
        /**
         * Refuse les valeurs nulles.
         *
         * @param around      ce depuis quoi {@code offset} est compté
         * @param offset      mètres d'espace depuis {@code around}
         * @param orientation l'orientation du véhicule
         * @param velocity    vitesse en mètres d'espace par seconde réelle
         * @param at          sa place dans la zone de vol
         */
        public Flying {
            Objects.requireNonNull(around, "around");
            Objects.requireNonNull(offset, "offset");
            Objects.requireNonNull(orientation, "orientation");
            Objects.requireNonNull(velocity, "velocity");
            Objects.requireNonNull(at, "at");
        }
    }

    /**
     * Un état propre à un mod : « en réparation », « à la dérive après un combat », « capturé ». Le véhicule suit
     * {@code anchor} comme un véhicule {@link Free}, et le moteur ne l'en sort jamais de lui-même ; le mod qui l'a mis
     * dans cet état l'en sort ({@code park}, {@code release}, {@code travel}…), et peut refuser que d'autres le fassent
     * (événements de véhicule).
     *
     * @param type    l'état du mod
     * @param anchor  sa place calculée ; une loi de mouvement du mod y fait ce qu'elle veut
     * @param params  ce que le mod y note, en JSON ou autre ; visible de tout client qui voit cet état
     * @param version la version de la forme de {@code params}, que le mod gère
     */
    record Custom(Id type, Anchor anchor, String params, int version) implements VesselState {
        /**
         * Refuse les valeurs nulles et une version négative.
         *
         * @param type    l'état du mod
         * @param anchor  sa place calculée
         * @param params  ce que le mod y note
         * @param version la version de la forme de {@code params}
         */
        public Custom {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(anchor, "anchor");
            Objects.requireNonNull(params, "params");
            if (version < 0) {
                throw new IllegalArgumentException("invalid state version " + version);
            }
        }
    }

    /**
     * Mené par un mod ou un moteur physique dans l'espace : la pose est celle qu'on lui donne, tenue en mémoire et
     * sauvegardée de loin en loin.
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
