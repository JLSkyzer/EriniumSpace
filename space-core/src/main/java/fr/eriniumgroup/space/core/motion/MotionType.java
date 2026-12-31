package fr.eriniumgroup.space.core.motion;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import java.util.function.Function;

/**
 * Une façon de se mouvoir qu'un mod ajoute : orbite perturbée, oscillation, suivi d'un autre objet. S'enregistre par
 * {@code RegisterSpaceEvent.motionType}, sur le serveur et le client.
 *
 * <p>Fil : {@link #read} et la fonction rendue sont appelés depuis n'importe quel fil, <strong>plusieurs à la
 * fois</strong> (serveur, client d'un joueur solo, lecteurs de l'instantané d'univers). Ni l'un ni l'autre ne doit
 * garder d'état modifiable partagé ; la fonction ne dépend que de ses paramètres et du contexte, pour donner la même
 * réponse partout.
 *
 * <p>Si le code lève une exception, elle est journalisée et la chose n'a pas de position. Des références en boucle
 * (A autour de B autour de A) sont détectées et refusées.
 */
public interface MotionType {

    /** {@return l'identifiant sous lequel les données désignent ce type} */
    Id id();

    /** {@return la version actuelle de la forme des paramètres ; à augmenter quand elle change} */
    default int version() {
        return 0;
    }

    /**
     * {@return les paramètres convertis à la version actuelle} Appelé pour des paramètres d'une version plus ancienne,
     * avant {@link #read}. Si la méthode lève, ils sont gardés tels quels, à leur version, et la chose n'a pas de
     * position. Des paramètres d'une version plus récente que {@link #version()} ne sont ni convertis, ni lus, ni
     * réécrits.
     *
     * @param params      les paramètres lus
     * @param fromVersion la version sous laquelle ils ont été écrits
     */
    default String upgrade(String params, int fromVersion) {
        return params;
    }

    /**
     * {@return la loi de ce mouvement, les paramètres lus une fois pour toutes}
     *
     * <p>La fonction rend la pose dans le repère du système, et non par rapport à {@code anchor.around()} : elle compose
     * elle-même avec {@code context.poseOf(anchor.around())}. Elle rend {@code null} si ce repère n'existe pas.
     *
     * @param anchor le repère et les paramètres, à la version actuelle
     * @throws IllegalArgumentException si les paramètres sont invalides
     */
    Function<MotionContext, Pose> read(Anchor anchor);

    /**
     * {@return the greatest speed this motion ever gives, in metres per second of universe time, next to what the thing
     * is around; infinite when it is not known} The engine keeps the thing in its searches with a margin of this speed
     * times the age of its last known place: with an infinite answer it asks for the place again at each tick of the
     * server where something is searched, even while the time of the universe stands still. That is right but costs
     * more. Too small an answer makes the thing be missed.
     *
     * <p>A law that turns its thing with the frame, as {@link Motion#FIXED} does, answers for a frame that does not
     * turn. Around one that may turn (a vessel, a thing on it), the engine does not use this speed: it keeps the thing
     * as being anywhere within the greatest {@link #distance}, or asks for its place again at each tick when that
     * distance is not known.
     *
     * @param motion the parameters, at the current version
     * @throws IllegalArgumentException if the parameters are invalid
     */
    default double maxSpeed(Motion motion) {
        return Double.POSITIVE_INFINITY;
    }

    /**
     * {@return the distances between which the thing always stays from what it is around, at any time, past or future;
     * {@link DistanceRange#ANY} when they are not known} The engine uses them to discard, without computing the motion,
     * what cannot be near a place. Too wide a range only costs time; too narrow a one makes the thing be forgotten, so
     * it is widened by what rounding may add to the place the law gives. Around a frame that may turn, a greatest distance
     * also spares asking for the place at each tick: see {@link #maxSpeed}.
     *
     * @param motion the parameters, at the current version
     * @throws IllegalArgumentException if the parameters are invalid
     */
    default DistanceRange distance(Motion motion) {
        return DistanceRange.ANY;
    }

    /**
     * The least and the greatest distance between a thing and what it is around, in metres.
     *
     * @param min the least one, zero when it is not known
     * @param max the greatest one, infinite when it is not known or when the thing leaves for good
     */
    record DistanceRange(double min, double max) {
        /** Nothing is known. */
        public static final DistanceRange ANY = new DistanceRange(0, Double.POSITIVE_INFINITY);

        /**
         * Checks the order.
         *
         * @param min the least distance
         * @param max the greatest distance
         * @throws IllegalArgumentException if the least one is negative or infinite, if the greatest one is below it,
         *                                  or if one is not a number
         */
        public DistanceRange {
            if (!(min >= 0 && min < Double.POSITIVE_INFINITY && max >= min)) {
                throw new IllegalArgumentException("invalid range of distances: " + min + " to " + max);
            }
        }
    }
}
