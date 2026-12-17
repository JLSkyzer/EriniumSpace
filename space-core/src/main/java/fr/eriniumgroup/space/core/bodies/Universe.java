package fr.eriniumgroup.space.core.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Collection;
import java.util.Optional;

/**
 * Les systèmes et les astres à un moment donné. Instantané immuable : il se lit depuis n'importe quel fil et ne change
 * pas sous les yeux de qui le lit. Après un changement d'astres, en redemander un.
 */
public interface Universe {

    /** {@return tous les systèmes} */
    Collection<StarSystem> systems();

    /**
     * {@return un système}
     *
     * @param id son identifiant
     */
    Optional<StarSystem> system(Id id);

    /** {@return tous les astres, de tous les systèmes} */
    Collection<Body> bodies();

    /**
     * {@return un astre}
     *
     * @param id son identifiant
     */
    Optional<Body> body(Id id);

    /**
     * {@return l'astre qui a une surface dans cette dimension ; le premier par identifiant s'ils sont plusieurs}
     *
     * @param dimension la dimension
     */
    Optional<Body> bodyByDimension(Id dimension);

    /**
     * {@return l'astre dont une surface contient ce bloc}
     *
     * @param dimension la dimension
     * @param x         x du bloc
     * @param y         y du bloc
     * @param z         z du bloc
     */
    Optional<Body> bodyAt(Id dimension, int x, int y, int z);

    /**
     * {@return tous les astres qui ont une surface dans cette dimension, par identifiant}
     *
     * @param dimension la dimension
     */
    Collection<Body> bodiesIn(Id dimension);

    /**
     * {@return la pose d'un astre ou de l'origine d'un système à un instant ; vide pour ce qui est inconnu et pour les
     * véhicules, objets et régions, que les services situent}
     *
     * @param ref  l'astre ou le système
     * @param time l'instant en secondes d'univers
     */
    Optional<Pose> poseOf(Ref ref, double time);

    /**
     * {@return l'astre qui domine ce point : celui de plus petite sphère d'influence qui le contient ; vide si aucune
     * ne le contient}
     *
     * @param at   le point
     * @param time l'instant en secondes d'univers
     */
    Optional<Body> dominantBodyAt(SpacePos at, double time);

    /**
     * {@return la distance en années-lumière entre deux points, du même système ou non}
     *
     * @param a un point
     * @param b l'autre
     * @throws IllegalArgumentException si un des systèmes est inconnu
     */
    double lightYears(SpacePos a, SpacePos b);
}
