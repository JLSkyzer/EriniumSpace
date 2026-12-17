package fr.eriniumgroup.space.api.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import java.util.Collection;
import java.util.List;

/**
 * Les astres et systèmes posés par le code. Ils sont sauvegardés avec le monde et survivent à {@code /reload}. Un data
 * pack de même identifiant l'emporte.
 *
 * <p>Chaque changement produit un nouvel instantané d'univers et publie {@code UniverseChangedEvent} ; posez en lot ce
 * qui peut l'être.
 */
public interface BodyService {

    /**
     * Ajoute ou remplace des astres, tous ou aucun. L'ordre de la liste est libre : un astre peut précéder son parent.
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
     * {@return {@code true} si l'astre a été retiré ; {@code false} s'il n'existe pas ou n'a pas été posé par le code}
     *
     * @param id     l'astre
     * @param policy que faire de ce qui en dépend
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si un mod annule, ou si la politique est
     *                                                         {@link RemovalPolicy#REFUSE} et que quelque chose en
     *                                                         dépend
     */
    boolean remove(Id id, RemovalPolicy policy);

    /**
     * Ajoute ou remplace des systèmes.
     *
     * @param systems les systèmes
     */
    void putSystems(Collection<StarSystem> systems);

    /**
     * {@return {@code true} si le système a été retiré ; {@code false} s'il n'existe pas ou n'a pas été posé par le
     * code}
     *
     * @param id le système
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException s'il contient encore quelque chose
     */
    boolean removeSystem(Id id);
}
