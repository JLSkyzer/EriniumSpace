package fr.eriniumgroup.space.core.motion;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import java.util.function.Function;

/**
 * Une façon de se mouvoir qu'un mod ajoute : orbite perturbée, oscillation, suivi d'un autre objet. S'enregistre par
 * {@code RegisterSpaceEvent.motionType}, sur le serveur et le client.
 *
 * <p>Fil : {@link #read} et la fonction rendue peuvent être appelés depuis le fil du serveur comme depuis celui du
 * client ; la fonction ne doit dépendre que de ses paramètres et du contexte, pour donner la même réponse partout.
 *
 * <p>Si le code lève une exception, elle est journalisée et la chose n'a pas de position. Des références en boucle
 * (A autour de B autour de A) sont détectées et refusées.
 */
public interface MotionType {

    /** {@return l'identifiant sous lequel les données désignent ce type} */
    Id id();

    /**
     * {@return la loi de ce mouvement, les paramètres lus une fois pour toutes}
     *
     * <p>La fonction rend la pose dans le repère du système, et non par rapport à {@code anchor.around()} : elle compose
     * elle-même avec {@code context.poseOf(anchor.around())}. Elle rend {@code null} si ce repère n'existe pas.
     *
     * @param anchor le repère et les paramètres
     * @throws IllegalArgumentException si les paramètres sont invalides
     */
    Function<MotionContext, Pose> read(Anchor anchor);
}
