package fr.eriniumgroup.space.api;

import fr.eriniumgroup.space.api.bodies.BodyService;
import fr.eriniumgroup.space.api.chunks.ChunkHoldService;
import fr.eriniumgroup.space.api.dimensions.DimensionService;
import fr.eriniumgroup.space.api.environment.EnvironmentService;
import fr.eriniumgroup.space.api.generation.ProceduralService;
import fr.eriniumgroup.space.api.meteors.MeteorService;
import fr.eriniumgroup.space.api.objects.ObjectService;
import fr.eriniumgroup.space.api.ownership.OwnershipService;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.api.surfaces.SurfaceService;
import fr.eriniumgroup.space.api.spaceevents.EventService;
import fr.eriniumgroup.space.api.sectors.SectorService;
import fr.eriniumgroup.space.api.spatial.SpatialService;
import fr.eriniumgroup.space.api.storage.SpaceStorage;
import fr.eriniumgroup.space.api.structures.StructureService;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.api.transit.ViewpointService;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.api.weather.SpaceWeatherService;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Optional;

/** Les services d'un serveur. Fil du serveur uniquement, sauf {@link #universe()}. */
public interface SpaceService {

    /** {@return l'instantané actuel des systèmes et des astres ; lisible depuis n'importe quel fil} */
    Universe universe();

    /** {@return l'heure de l'univers, en secondes} */
    double time();

    /** {@return le nombre de secondes d'univers par seconde réelle} */
    double timeRate();

    /**
     * Pose l'heure de l'univers, en avant ou en arrière, et la sauvegarde : {@code setTime(time() + d)} fait sauter du
     * temps. Les clients la reçoivent aussitôt et {@code UniverseTimeSetEvent} est publié.
     *
     * <p>Ce que les choses ont heurté jusque-là et qui attendait son tour est d'abord jugé d'un coup, quels que soient les
     * réglages qui étalent ce travail : sur un serveur chargé, cet appel peut être long. C'est dit à la fin du tick, avec
     * l'heure où cela a eu lieu.
     *
     * <p>Tout ce qui est daté en heure d'univers suit : un trajet, la fin d'un objet ou d'une région arrivent plus tôt ou
     * plus tard. Les événements spatiaux sautés par un bond en avant entrent dans l'historique sans qu'on en soit prévenu,
     * comme ceux d'un arrêt du serveur ; après un retour en arrière, ceux déjà passés ne sont pas refaits tant que
     * l'historique les garde.
     *
     * @param seconds l'heure en secondes d'univers
     * @throws IllegalArgumentException si elle n'est pas finie
     * @throws IllegalStateException    pendant que le moteur demande à un mod où est une chose ou de quoi elle est faite :
     *                                  la réponse serait celle d'une autre heure
     */
    void setTime(double seconds);

    /**
     * Change la vitesse de l'heure de l'univers, et la sauvegarde.
     *
     * @param rate secondes d'univers par seconde réelle, zéro pour l'arrêter
     * @throws IllegalArgumentException si la valeur est négative, indéfinie ou au-delà du maximum configuré
     */
    void setTimeRate(double rate);

    /**
     * {@return la pose actuelle d'une chose : astre, système, véhicule, objet ou région ancrée ; vide si elle n'existe
     * pas ou n'a pas de place}
     *
     * @param ref la chose
     */
    Optional<Pose> poseOf(Ref ref);

    /**
     * {@return la pose d'une chose à un instant donné ; ce qui ne se calcule pas d'avance (véhicule piloté) est rendu à
     * sa pose actuelle}
     *
     * @param ref  la chose
     * @param time l'instant en secondes d'univers
     */
    Optional<Pose> poseOf(Ref ref, double time);

    /**
     * {@return la pose d'une place : le mouvement d'une ancre évalué à un instant ; vide si son repère n'existe pas ou
     * si sa loi est d'un mod absent}
     *
     * @param anchor la place, par exemple celle d'un événement ou d'une région
     * @param time   l'instant en secondes d'univers
     */
    Optional<Pose> poseOf(Anchor anchor, double time);

    /** {@return les astres et systèmes posés par le code} */
    BodyService bodies();

    /** {@return les véhicules} */
    VesselService vessels();

    /** {@return les objets libres} */
    ObjectService objects();

    /** {@return les régions} */
    RegionService regions();

    /** {@return les événements spatiaux} */
    EventService events();

    /** {@return le stockage offert aux mods} */
    SpaceStorage storage();

    /** {@return les changements de monde} */
    TransitService transits();

    /** {@return les points de vue des joueurs dans l'espace} */
    ViewpointService viewpoints();

    /** {@return les propriétaires et leurs droits} */
    OwnershipService ownership();

    /** {@return le jour, la météo et la graine propres à chaque monde} */
    DimensionService dimensions();

    /** {@return les zones de vol et les espaces à parcelles, qui se déclarent et se retirent en cours de partie} */
    fr.eriniumgroup.space.api.layouts.LayoutService layouts();

    /** {@return les réglages du moteur, pour tout le serveur, un monde ou un astre} */
    fr.eriniumgroup.space.api.settings.SettingsService settings();

    /** {@return les chunks tenus chargés sans joueur} */
    ChunkHoldService chunks();

    /** {@return les constructions : plans, capture, import et export des structures de Minecraft} */
    StructureService structures();

    /** {@return l'univers procédural : cellules de la galaxie engendrées à la demande, astres matérialisés à l'usage} */
    ProceduralService procedural();

    /** {@return les mondes des surfaces d'astres : leur état, leur création à la demande, leur déchargement au repos} */
    SurfaceService surfaces();

    /** {@return les conditions en tout point : gravité, air, température, rayonnement, grandeurs des mods} */
    EnvironmentService environment();

    /** {@return la météo de l'espace et des mondes : activité des étoiles, orages, temps d'un monde} */
    SpaceWeatherService weather();

    /** {@return les météorites : le moteur n'en fait tomber aucune de lui-même} */
    MeteorService meteors();

    /** {@return les volumes étanches : des pièces avec leurs propres conditions} */
    fr.eriniumgroup.space.api.environment.VolumeService volumes();

    /** {@return les zones : des volumes avec un effet, et qui est dedans} */
    fr.eriniumgroup.space.api.zones.ZoneService zones();

    /** {@return the points of things: hits, repairs, destruction} */
    fr.eriniumgroup.space.api.damage.IntegrityService integrity();

    /** {@return searches in space: what is near, what a line meets, what hides what} */
    SpatialService spatial();

    /** {@return the sectors of space: which ones are awake, what fills them, and how to keep them awake} */
    SectorService sectors();

    /**
     * {@return la graine de l'univers, écrite une fois à la création du monde de jeu ; les graines des mondes en sont
     * dérivées}
     */
    long seed();
}
