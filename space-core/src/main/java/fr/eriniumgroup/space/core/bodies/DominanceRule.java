package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import java.util.Optional;

/**
 * Ce qui dit quel astre domine un point, à la place ou en plus de la règle du moteur : points de Lagrange, sphères qui
 * ne sont pas rondes, couloir entre deux astres, astre qui ne domine que certaines heures. La domination décide autour
 * de quoi un véhicule à la dérive s'ancre, la pesanteur, l'air et le bouclier magnétique d'un point de l'espace, et le
 * freinage d'atmosphère.
 *
 * <p>Déclarée par {@code RegisterSpaceEvent.dominanceRule}, sur le serveur et sur le client : elle doit donner la même
 * réponse des deux côtés pour les mêmes arguments. Les règles s'appliquent de la plus petite {@link #priority()} à la
 * plus grande, à égalité par identifiant : chacune reçoit la réponse des précédentes, la dernière a le dernier mot.
 *
 * <p><b>Une règle est une fonction pure</b>, appelée de plusieurs fils et très souvent : elle ne garde rien et ne coûte
 * presque rien. Elle ne rappelle pas {@link Universe#dominantBodyAt} (elle se rappellerait elle-même) : la réponse des
 * règles précédentes lui est donnée. Une réponse qui n'est pas un astre de cet univers, dans le système du point, est
 * ignorée, comme une règle qui lève : l'erreur est journalisée.
 */
public interface DominanceRule {

    /** {@return l'identifiant de la règle} */
    Id id();

    /** {@return sa place : la plus grande a le dernier mot} */
    default int priority() {
        return 0;
    }

    /**
     * {@return l'astre qui domine ce point}
     *
     * @param universe les astres et leurs places
     * @param at       le point
     * @param time     l'instant en secondes d'univers
     * @param current  la réponse jusqu'ici : celle du moteur, puis des règles de priorité plus petite ; rendez-la telle
     *                 quelle pour ne rien changer
     */
    Optional<Body> apply(Universe universe, SpacePos at, double time, Optional<Body> current);
}
