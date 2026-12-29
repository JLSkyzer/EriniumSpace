package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/**
 * La vue que le serveur donne à ce joueur : seulement ce qui lui est visible. Les poses se calculent sur place, à
 * l'heure estimée du serveur.
 */
public interface ClientSpace {

    /** {@return les systèmes et les astres} */
    Universe universe();

    /** {@return l'heure d'univers estimée, en secondes} */
    double time();

    /** {@return le nombre de secondes d'univers par seconde réelle, 0 quand le temps est arrêté} */
    double timeRate();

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

    /**
     * {@return la pose d'une place connue du client, comme celle d'un événement ou d'une destination}
     *
     * @param anchor la place
     * @param time   l'instant en secondes d'univers
     */
    Optional<Pose> poseOf(Anchor anchor, double time);

    /** {@return les véhicules connus} */
    Collection<VesselView> vessels();

    /** {@return les objets libres connus} */
    Collection<ObjectView> objects();

    /** {@return les régions connues} */
    Collection<RegionView> regions();

    /** {@return les zones connues} */
    Collection<ZoneView> zones();

    /** {@return les événements spatiaux connus, en cours ou programmés} */
    Collection<EventView> events();

    /**
     * {@return les météorites en vol dont le serveur a prévenu ce client : celles des mondes où il est passé} Vide par
     * défaut, et quand {@code meteors.announce} est faux sur le serveur. {@link #listen} prévient quand une arrive ou
     * part ; leur place, elle, se calcule à chaque image ({@link MeteorView#positionAt}).
     */
    default Collection<MeteorView> meteors() {
        return List.of();
    }

    /**
     * {@return de quoi ne plus être prévenu}
     *
     * @param changed appelé sur le fil du client quand quelque chose ci-dessus change
     */
    Runnable listen(Runnable changed);

    /**
     * {@return les destinations d'un véhicule, demandées au serveur} Se complète sur le fil du client ; exceptionnellement
     * si la connexion se ferme avant la réponse.
     *
     * @param vessel le véhicule
     */
    CompletionStage<DestinationsReply> requestDestinations(UUID vessel);

    /**
     * {@return la réponse du serveur à une demande de départ} Il revérifie tout ; le nouvel état se lit ensuite dans
     * {@link #vessels()}. Se complète comme {@link #requestDestinations}.
     *
     * @param vessel le véhicule
     * @param to     la destination
     */
    CompletionStage<TravelReply> requestTravel(UUID vessel, Destination to);

    /**
     * {@return les conditions autour du joueur} Vide tant que rien ne les a demandées ({@link #watchEnvironment}), ou
     * que le serveur n'a pas encore répondu.
     */
    default Optional<LocalEnvironment> localEnvironment() {
        return Optional.empty();
    }

    /**
     * Demande au serveur les conditions autour du joueur, pour {@link #localEnvironment}, tant que la poignée rendue
     * n'est pas exécutée : sans personne qui le demande, rien n'est envoyé.
     *
     * @return de quoi ne plus les demander
     */
    default Runnable watchEnvironment() {
        return () -> {
        };
    }

    /**
     * {@return la pression autour du joueur, en kilopascals, telle que le serveur la dit} Vide quand personne ne la dit,
     * ou tant que le client ne l'a pas demandée : le serveur ne l'envoie que si le réglage
     * {@code environment.client.vacuumSound} du client est vrai.
     */
    default OptionalDouble localPressure() {
        return OptionalDouble.empty();
    }

    /**
     * {@return l'altitude là où est le joueur : présente quand il est à la surface d'un astre qui porte
     * {@code eriniumspace:environment} et que ce joueur le voit, vide ailleurs, et par défaut}
     */
    default Optional<LocalAltitude> localAltitude() {
        return Optional.empty();
    }

    /**
     * {@return ce qu'on voit du ciel là où est le joueur, à cet instant : présent aux mêmes conditions que
     * {@link #localAltitude()}, vide ailleurs, et par défaut} Vide, la visibilité vaut 1 partout. À lire à chaque image :
     * le jour, la hauteur et la pluie changent sans que {@link #listen} le dise.
     */
    default Optional<LocalSky> localSky() {
        return Optional.empty();
    }
}
