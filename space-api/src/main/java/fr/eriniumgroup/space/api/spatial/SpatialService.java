package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Predicate;

/** Recherches dans l'espace : astres, véhicules, objets et régions ancrées. */
public interface SpatialService {

    /**
     * {@return la première chose touchée}
     *
     * @param from        le départ
     * @param direction   la direction, de longueur quelconque
     * @param maxDistance la portée en mètres
     * @param filter      ce qu'on cherche
     */
    Optional<Hit> raycast(SpacePos from, Vec3d direction, double maxDistance, Predicate<Ref> filter);

    /**
     * {@return tout ce qui est à cette distance}
     *
     * @param centre le point
     * @param radius la distance en mètres
     * @param filter ce qu'on cherche
     */
    Collection<Ref> within(SpacePos centre, double radius, Predicate<Ref> filter);
}
