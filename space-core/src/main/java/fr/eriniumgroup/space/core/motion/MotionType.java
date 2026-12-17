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
}
