package fr.eriniumgroup.space.api.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import java.util.Collection;
import java.util.List;

/**
 * Les astres et systèmes changés en cours de partie.
 *
 * <p><strong>Priorité.</strong> Ce qui est changé ici est sauvegardé avec le monde et l'emporte sur les data packs, qui
 * l'emportent eux-mêmes sur les déclarations du code ({@code RegisterSpaceEvent}). Cela survit à {@code /reload} et au
 * redémarrage. Un retrait laisse une marque : l'astre ne revient pas du data pack ou du code. {@link #reset} annule
 * le changement et rend ce que disent les data packs et le code.
 *
 * <p>Chaque changement produit un nouvel instantané d'univers et publie {@code UniverseChangedEvent} ; posez en lot ce
 * qui peut l'être.
 */
public interface BodyService {

    /**
     * Ajoute ou remplace des astres, tous ou aucun. L'ordre de la liste est libre : un astre peut précéder son parent.
     * Au retour, {@code universe().body(id)} rend ceux-là ; sinon l'appel a levé.
     *
     * @param bodies les astres
     * @throws IllegalArgumentException si un parent ou un système manque, ou si des mouvements forment une boucle
     */
    void put(Collection<Body> bodies);

    /**
     * Ajoute ou remplace un astre.
     *
     * @param body l'astre
     */
    default void put(Body body) {
        put(List.of(body));
    }

    /**
     * {@return {@code true} si l'astre a été retiré ; {@code false} s'il n'existe pas} D'où qu'il vienne : data pack,
     * code ou {@link #put}.
     *
     * @param id     l'astre
     * @param policy que faire de ce qui en dépend
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si un mod annule ({@code CANCELLED}), ou si quelque chose
     *                                                         en dépend et ne peut pas ou ne doit pas être rattaché
     *                                                         ({@code IN_USE})
     */
    boolean remove(Id id, RemovalPolicy policy);

    /**
     * {@return {@code true} si un changement de cet astre a été annulé ; {@code false} s'il n'y en avait pas} Si aucun
     * data pack ni code ne le déclare, il disparaît, comme par {@code remove(id, REFUSE)}.
     *
     * @param id l'astre
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException s'il disparaîtrait et que quelque chose en dépend
     */
    boolean reset(Id id);

    /**
     * Ajoute ou remplace des systèmes, avec la même priorité que les astres.
     *
     * @param systems les systèmes
     */
    void putSystems(Collection<StarSystem> systems);

    /**
     * {@return {@code true} si le système a été retiré ; {@code false} s'il n'existe pas}
     *
     * @param id le système
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException s'il contient encore quelque chose
     */
    boolean removeSystem(Id id);

    /**
     * {@return {@code true} si un changement de ce système a été annulé ; {@code false} s'il n'y en avait pas}
     *
     * @param id le système
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException s'il disparaîtrait et contient encore quelque chose
     */
    boolean resetSystem(Id id);
}
