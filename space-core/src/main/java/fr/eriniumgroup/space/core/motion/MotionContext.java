package fr.eriniumgroup.space.core.motion;

import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Optional;

/**
 * Ce qu'une loi de mouvement ou un planificateur de trajet peut demander à l'univers, à un instant donné. Fourni par
 * le moteur ; valable pendant l'appel seulement.
 */
public interface MotionContext {

    /** {@return l'instant de ce contexte, en secondes d'univers} */
    double time();

    /**
     * {@return le même contexte à un autre instant, pour prévoir où sera une cible}
     *
     * <p>Ce qui ne se calcule pas d'avance (un véhicule piloté, un objet retiré entre-temps) reste à sa pose connue.
     *
     * @param time l'instant, en secondes d'univers
     */
    MotionContext at(double time);

    /**
     * {@return la pose de la chose désignée à l'instant du contexte, vide si elle n'existe pas ou n'a pas de place}
     *
     * @param ref la chose
     */
    Optional<Pose> poseOf(Ref ref);

    /**
     * {@return la pose d'une destination à l'instant du contexte, vide si elle n'existe plus ou si son type est
     * inconnu}
     *
     * @param destination la destination
     */
    Optional<Pose> poseOf(Destination destination);
}
