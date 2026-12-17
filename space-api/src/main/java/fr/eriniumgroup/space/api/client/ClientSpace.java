package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * La vue que le serveur donne à ce joueur : seulement ce qui lui est visible. Les poses se calculent sur place, à
 * l'heure estimée du serveur.
 */
public interface ClientSpace {

    /** {@return les systèmes et les astres} */
    Universe universe();

    /** {@return l'heure d'univers estimée, en secondes} */
    double time();

    /** {@return d'où le joueur regarde l'espace, vide là où il n'y a pas de ciel spatial} */
    Optional<Pose> viewpoint();

    /**
     * {@return la pose actuelle d'une chose connue du client}
     *
     * @param ref la chose
     */
    Optional<Pose> poseOf(Ref ref);

    /**
     * {@return la pose d'une chose à un instant}
     *
     * @param ref  la chose
     * @param time l'instant en secondes d'univers
     */
    Optional<Pose> poseOf(Ref ref, double time);

    /** {@return les véhicules connus} */
    Collection<VesselView> vessels();

    /** {@return les objets libres connus} */
    Collection<ObjectView> objects();

    /** {@return les régions connues} */
    Collection<RegionView> regions();

    /** {@return les événements spatiaux connus, en cours ou programmés} */
    Collection<EventView> events();

    /**
     * {@return de quoi ne plus être prévenu}
     *
     * @param changed appelé sur le fil du client quand quelque chose ci-dessus change
     */
    Runnable listen(Runnable changed);

    /**
     * Demande au serveur les destinations d'un véhicule.
     *
     * @param vessel le véhicule
     * @param reply  appelé sur le fil du client avec la réponse, vide si le joueur n'a pas le droit
     */
    void requestDestinations(UUID vessel, Consumer<List<MapEntry>> reply);

    /**
     * Demande au serveur un départ. Il revérifie tout ; le résultat se lit dans {@link #vessels()}.
     *
     * @param vessel le véhicule
     * @param to     la destination
     */
    void requestTravel(UUID vessel, Destination to);
}
