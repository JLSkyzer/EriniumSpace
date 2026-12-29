package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;

/**
 * Avec quelle force l'air de l'astre qui le domine freine un engin, dans un monde de vol : coque qui fend l'air,
 * parachute, champ qui le repousse. Déclarée par {@code RegisterSpaceEvent.atmosphereDragRule}. Les facteurs de toutes
 * les règles se multiplient : 1 laisse le frein de sa fiche (ce qu'une règle dit des engins qui ne sont pas les siens),
 * 0 le retire, 0,5 le divise par deux, 3 le triple. Un facteur négatif compte pour 0 ; ce qui n'est pas un nombre fini,
 * ou une exception, compte pour 1.
 *
 * <p>Demandée sur le fil du serveur tous les {@code environment.sampleTicks} pour chaque engin en vol dans un air : une
 * réponse qui change (un parachute gardé dans {@link Vessel#data()}) prend effet dans ce délai. Elle ne met à l'échelle
 * que le frein : elle ne crée pas d'air là où il n'y en a pas, et la portance d'une aile reste celle de l'air. Sans
 * effet à la surface d'un astre, où l'air est celui du monde. Elle ne touche que l'engin du véhicule : ce qu'il traîne
 * sans être un véhicule garde le frein de sa fiche.
 */
public interface AtmosphereDragRule {

    /** {@return son identifiant} */
    Id id();

    /**
     * {@return le facteur du frein de l'air sur cet engin}
     *
     * @param vessel l'engin
     * @param around l'astre qui le domine
     */
    double factor(Vessel vessel, Body around);
}
