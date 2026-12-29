package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;

/**
 * Avec quelle force le moteur attire un engin vers l'astre qui le domine, dans un monde de vol : vol stationnaire,
 * répulseur, coque plus lourde. Déclarée par {@code RegisterSpaceEvent.radialGravityRule}. Les facteurs de toutes les
 * règles se multiplient : 1 laisse l'attraction telle quelle (ce qu'une règle dit des engins qui ne sont pas les siens),
 * 0 la retire (l'engin reste en l'air), 0,5 la divise par deux, 2 la double. Un facteur négatif compte pour 0 ; ce qui
 * n'est pas un nombre fini, ou une exception, compte pour 1.
 *
 * <p>Demandée sur le fil du serveur tous les {@code environment.axion.radialSampleTicks} pour chaque engin qui peut être
 * attiré : une réponse qui change (un bouton de vol stationnaire gardé dans {@link Vessel#data()}) prend effet dans ce
 * délai. Elle ne fait que mettre à l'échelle ce que le moteur attirerait : elle ne crée pas d'attraction là où il n'y en
 * a pas ({@code environment.axion.radialGravity} coupé, zone ou région qui dit la pesanteur). Elle ne change pas le
 * poids des joueurs. Des engins amarrés ou remorqués partagent leurs forces : une règle qui en retient un doit retenir
 * aussi ceux qui lui sont attachés.
 */
public interface RadialGravityRule {

    /** {@return son identifiant} */
    Id id();

    /**
     * {@return le facteur de l'attraction de cet engin vers l'astre}
     *
     * @param vessel l'engin
     * @param around l'astre qui l'attire
     */
    double factor(Vessel vessel, Body around);
}
