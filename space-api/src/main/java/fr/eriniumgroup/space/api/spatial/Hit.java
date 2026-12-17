package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Ref;

/** Ce qu'un rayon a touché. */
public interface Hit {

    /** {@return la chose touchée} */
    Ref ref();

    /** {@return l'endroit} */
    SpacePos position();

    /** {@return la distance depuis le départ, en mètres} */
    double distance();
}
