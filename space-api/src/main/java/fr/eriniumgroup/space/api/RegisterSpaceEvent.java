package fr.eriniumgroup.space.api;

import fr.eriniumgroup.space.api.bodies.ComponentKey;
import fr.eriniumgroup.space.api.clock.ClockPolicy;
import fr.eriniumgroup.space.api.damage.DamageRule;
import fr.eriniumgroup.space.api.damage.DestructionRule;
import fr.eriniumgroup.space.api.dimensions.LevelClock;
import fr.eriniumgroup.space.api.dimensions.LevelWeather;
import fr.eriniumgroup.space.api.environment.AirtightRule;
import fr.eriniumgroup.space.api.environment.EnvironmentProtection;
import fr.eriniumgroup.space.api.environment.EnvironmentProvider;
import fr.eriniumgroup.space.api.environment.EnvironmentRule;
import fr.eriniumgroup.space.api.generation.SystemGenerator;
import fr.eriniumgroup.space.api.layouts.FlightArrangement;
import fr.eriniumgroup.space.api.meteors.MeteorCraterLaw;
import fr.eriniumgroup.space.api.meteors.MeteorTrajectory;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.api.ownership.OwnershipProvider;
import fr.eriniumgroup.space.api.regions.MachineOwners;
import fr.eriniumgroup.space.api.regions.OverlapRule;
import fr.eriniumgroup.space.api.surfaces.SurfaceProvider;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.spaceevents.EventCondition;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.api.sectors.SectorFiller;
import fr.eriniumgroup.space.api.spatial.CollisionRule;
import fr.eriniumgroup.space.api.spatial.PhysicalProfileRule;
import fr.eriniumgroup.space.api.storage.StorageBackendFactory;
import fr.eriniumgroup.space.api.storage.TableMigration;
import fr.eriniumgroup.space.api.vessels.AtmosphereDragRule;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.PilotableBodyDecorator;
import fr.eriniumgroup.space.api.vessels.RadialGravityRule;
import fr.eriniumgroup.space.api.vessels.TrajectoryLoadingRule;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.api.vessels.VesselAttachmentType;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.core.Id;
import com.google.gson.JsonElement;
import java.util.function.Function;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.DominanceRule;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.environment.AltitudeLawType;
import fr.eriniumgroup.space.core.environment.SkyVisibilityType;
import fr.eriniumgroup.space.core.environment.SolarLaw;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.regions.CellSpace;
import fr.eriniumgroup.space.core.spatial.SpatialIndexFactory;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.fml.event.IModBusEvent;

/**
 * Le moment où les mods déclarent leur contenu, une fois au chargement, sur le client comme sur le serveur. Publié sur
 * le bus du mod :
 *
 * <pre>{@code
 * modBus.addListener((RegisterSpaceEvent event) -> event.vesselType(new MyShip()));
 * }</pre>
 *
 * <p>Deux déclarations du même identifiant dans le même registre lèvent {@link IllegalStateException}, qui nomme les
 * deux mods, sauf à dire qu'on remplace ({@link #replacing}). Un identifiant prend l'espace de noms de son mod. Le
 * moteur en publie la seule implémentation.
 */
public abstract class RegisterSpaceEvent extends Event implements IModBusEvent {

    /** Réservé au moteur. */
    protected RegisterSpaceEvent() {
    }

    /**
     * Déclare un système stellaire. Un data pack de même identifiant l'emporte, et un changement par
     * {@code BodyService} l'emporte sur les deux.
     *
     * @param system le système
     */
    public abstract void system(StarSystem system);

    /**
     * Déclare un astre. Un data pack de même identifiant l'emporte, et un changement par {@code BodyService} l'emporte
     * sur les deux.
     *
     * @param body l'astre
     */
    public abstract void body(Body body);

    /**
     * Déclare une loi de mouvement.
     *
     * @param type la loi
     */
    public abstract void motionType(MotionType type);

    /**
     * Déclare un composant d'astre ou de système : ses valeurs venues des data packs sont alors vérifiées au
     * chargement.
     *
     * @param key la clé du composant
     */
    public abstract void component(ComponentKey<?> key);

    /**
     * Déclare une zone de vol sans data pack. Un data pack du même nom la remplace ; {@code SpaceService.layouts()} la
     * change en cours de partie.
     *
     * @param name son nom
     * @param zone la zone
     */
    public abstract void flightZone(Id name, FlightZone zone);

    /**
     * Déclare un espace à parcelles sans data pack, avec les mêmes priorités que {@link #flightZone}.
     *
     * @param name  son nom
     * @param space l'espace
     */
    public abstract void cellSpace(Id name, CellSpace space);

    /**
     * Déclare un rangement des véhicules en vol, qu'une zone nomme dans {@code arrangement}.
     *
     * @param id          son identifiant
     * @param arrangement le rangement
     */
    public abstract void flightArrangement(Id id, FlightArrangement arrangement);

    /**
     * Déclare un type de véhicule.
     *
     * @param type le type
     */
    public abstract void vesselType(VesselType type);

    /**
     * Déclare un type de destination.
     *
     * @param type le type
     */
    public abstract void destinationType(DestinationType type);

    /**
     * Déclare une façon de calculer les trajets. Le type de véhicule la désigne par son identifiant.
     *
     * @param planner le planificateur
     */
    public abstract void trajectoryPlanner(TrajectoryPlanner planner);

    /**
     * Déclare des données qu'un mod attache aux véhicules, les siens ou ceux d'un autre.
     *
     * @param type l'attache
     */
    public abstract void vesselAttachment(VesselAttachmentType type);

    /**
     * Déclare un filtre sur ce que les clients reçoivent.
     *
     * @param filter le filtre
     */
    public abstract void visibilityFilter(VisibilityFilter filter);

    /**
     * Déclare une heure du jour pour des mondes.
     *
     * @param clock l'horloge
     */
    public abstract void levelClock(LevelClock clock);

    /**
     * Déclare une météo pour des mondes.
     *
     * @param weather la météo
     */
    public abstract void levelWeather(LevelWeather weather);

    /**
     * Déclare une loi d'activité des étoiles. Le serveur la choisit par étoile dans ses réglages
     * ({@code weather.solar}) ; les lois {@code eriniumspace:fixed} et {@code eriniumspace:seeded_cycle} sont celles du
     * moteur. Une loi absente (mod retiré) laisse le réglage tel quel et l'étoile suit {@code eriniumspace:fixed}.
     *
     * @param id  son identifiant
     * @param law la loi
     */
    public abstract void solarLaw(Id id, SolarLaw law);

    /**
     * Déclare une loi de vol de météorite, choisie par {@code MeteorSpec.trajectory} ; {@code eriniumspace:ballistic} est
     * celle du moteur.
     *
     * @param id  son identifiant
     * @param law la loi
     */
    public abstract void meteorTrajectory(Id id, MeteorTrajectory law);

    /**
     * Déclare une loi de cratère de météorite, choisie par {@code MeteorSpec.crater} ; {@code eriniumspace:crater} et
     * {@code eriniumspace:no_crater} sont celles du moteur.
     *
     * @param id  son identifiant
     * @param law la loi
     */
    public abstract void meteorCrater(Id id, MeteorCraterLaw law);

    /**
     * Propose de donner un corps physique aux véhicules. Les fournisseurs sont essayés dans l'ordre de leur
     * déclaration ; le premier qui répond l'emporte.
     *
     * @param provider le fournisseur
     */
    public abstract void vesselBodyProvider(VesselBodyProvider provider);

    /**
     * Déclare un décorateur des corps pilotables.
     *
     * @param id        son identifiant
     * @param decorator le décorateur
     */
    public abstract void pilotableBodyDecorator(Id id, PilotableBodyDecorator decorator);

    /**
     * Déclare un type d'objet libre.
     *
     * @param type le type
     */
    public abstract void objectType(SpaceObjectType type);

    /**
     * Déclare un type de région.
     *
     * @param type le type
     */
    public abstract void regionType(RegionType type);

    /**
     * Déclare un résolveur de propriétaire de machine : à qui est le faux joueur d'un mod. Facultatif.
     *
     * @param resolver le résolveur
     */
    public abstract void machineOwner(MachineOwners resolver);

    /**
     * Déclare une règle de chevauchement des régions : elle tranche avant les types. Facultatif.
     *
     * @param rule la règle
     */
    public abstract void overlapRule(OverlapRule rule);

    /**
     * Déclare une règle de plafonds par propriétaire (véhicules, régions, zones, chunks tenus, poses en cours) : elle
     * passe avant les grades, les permissions et les réglages. Facultatif.
     *
     * @param id   l'identifiant de la règle
     * @param rule la règle
     */
    public abstract void ownerLimit(Id id, OwnerLimit rule);

    /**
     * Déclare un type d'événement spatial.
     *
     * @param type le type
     */
    public abstract void eventType(SpaceEventType type);

    /**
     * Déclare un scénario : une suite d'événements démarrée par {@code EventService.startScenario}. Un data pack de même
     * identifiant l'emporte.
     *
     * @param scenario le scénario
     */
    public abstract void scenario(Scenario scenario);

    /**
     * Déclare une condition utilisable dans les scénarios des data packs : {@code {"yourmod:name": <valeur>}}.
     *
     * @param id     son nom, dans l'espace de noms du mod
     * @param reader lit la valeur ; une valeur illisible lève {@link IllegalArgumentException} et écarte le fichier
     */
    public abstract void eventCondition(Id id, Function<JsonElement, EventCondition> reader);

    /**
     * Déclare une sorte de propriétaire : faction, ville, entreprise.
     *
     * @param provider le fournisseur
     */
    public abstract void ownershipProvider(OwnershipProvider provider);

    /**
     * Propose une façon de rattraper le temps passé serveur arrêté. La configuration choisit laquelle sert.
     *
     * @param policy la règle
     */
    public abstract void clockPolicy(ClockPolicy policy);

    /**
     * Propose un support de stockage. La configuration choisit lequel sert ; par défaut des fichiers.
     * Une configuration qui nomme un support non déclaré empêche le serveur de démarrer.
     *
     * @param id      l'identifiant à écrire dans la configuration
     * @param factory la fabrique
     */
    public abstract void storageBackend(Id id, StorageBackendFactory factory);

    /**
     * Déclare un générateur de systèmes pour l'univers procédural. Il sert si le réglage {@code procedural.generator} le
     * nomme, s'il se dit {@link SystemGenerator#automatic()}, ou quand un mod le nomme à {@code ProceduralService.realize}.
     *
     * @param generator le générateur
     */
    public abstract void systemGenerator(SystemGenerator generator);

    /**
     * Ajoute une règle à celle qui dit quel astre domine un point : voir {@link DominanceRule}. À déclarer sur le serveur et
     * sur le client.
     *
     * @param rule la règle
     */
    public abstract void dominanceRule(DominanceRule rule);

    /**
     * Adds a rule that changes the body of things, those of other mods included: see {@link PhysicalProfileRule}.
     *
     * @param rule the rule
     */
    public abstract void physicalProfile(PhysicalProfileRule rule);

    /**
     * Declares what happens when two things of space meet: see {@link CollisionRule}. Things only meet when a
     * {@code PhysicalProfile} says so.
     *
     * @param rule the rule
     */
    public abstract void collisionRule(CollisionRule rule);

    /**
     * Adds a rule that changes the hits things receive, those of other mods included: see {@link DamageRule}. Things only
     * have points when a {@code PhysicalProfile} says so.
     *
     * @param rule the rule
     */
    public abstract void damageRule(DamageRule rule);

    /**
     * Adds a rule that says what destroys a thing, what becomes of it and what it leaves: see {@link DestructionRule}.
     *
     * @param rule the rule
     */
    public abstract void destructionRule(DestructionRule rule);

    /**
     * Declares a way of sorting space for searches. It serves when the setting {@code spatial.index} names it. If it
     * throws while the server runs, or finds a thing that is {@code null}, the error is logged and the plainest index of
     * the engine takes its place.
     *
     * @param factory what makes it
     */
    public abstract void spatialIndex(SpatialIndexFactory factory);

    /**
     * Declares what puts things in space where someone comes for the first time: see {@link SectorFiller}. It fills in its
     * turn the sectors that others have filled in this world before.
     *
     * @param filler what fills them
     */
    public abstract void sectorFiller(SectorFiller filler);

    /**
     * Déclare un fournisseur de surface : ce qui fabrique le monde d'une surface d'astre à la place du modèle de data pack.
     * Une surface le choisit par son champ {@code provider}.
     *
     * @param provider le fournisseur
     */
    public abstract void surfaceProvider(SurfaceProvider provider);

    /**
     * Déclare la conversion d'une table de mod vers sa version actuelle.
     *
     * @param migration la conversion
     */
    public abstract void tableMigration(TableMigration migration);

    /**
     * Déclare un fournisseur d'environnement. Les identifiants {@code eriniumspace:body} et {@code eriniumspace:region}
     * sont ceux des couches du moteur, et refusés.
     *
     * @param provider le fournisseur
     */
    public abstract void environmentProvider(EnvironmentProvider provider);

    /**
     * Déclare une règle d'étanchéité : quelles faces de quels blocs retiennent l'air d'un volume.
     *
     * @param rule la règle
     */
    public abstract void airtightRule(AirtightRule rule);

    /**
     * Déclare une règle disant avec quelle force le moteur attire un engin vers l'astre proche : aucune pour un engin en
     * vol stationnaire.
     *
     * @param rule la règle
     */
    public abstract void radialGravityRule(RadialGravityRule rule);

    /**
     * Déclare une règle disant avec quelle force l'air de l'astre proche freine un engin en vol : aucune pour une coque
     * qui ne le sent pas, davantage pour un parachute.
     *
     * @param rule la règle
     */
    public abstract void atmosphereDragRule(AtmosphereDragRule rule);

    /**
     * Déclare une règle disant pour quels engins en vol le moteur fait charger la course devant eux.
     *
     * @param rule la règle
     */
    public abstract void trajectoryLoadingRule(TrajectoryLoadingRule rule);

    /**
     * Déclare une loi d'altitude, que les astres nomment dans le champ {@code altitude} de leur
     * {@code BodyEnvironment}.
     *
     * @param law la loi
     */
    public abstract void altitudeLaw(AltitudeLawType law);

    /**
     * Déclare une loi de visibilité du ciel, que les astres nomment dans le champ {@code sky} de leur
     * {@code BodyEnvironment}. {@code eriniumspace:daylight} est celle du moteur.
     *
     * @param law la loi
     */
    public abstract void skyVisibility(SkyVisibilityType law);

    /**
     * Déclare un type de zone.
     *
     * @param type le type
     */
    public abstract void zoneType(ZoneType type);

    /**
     * Déclare une sorte de forme de zone. {@code eriniumspace:box}, {@code eriniumspace:sphere} et
     * {@code eriniumspace:cells} sont celles du moteur ({@code ZoneShapes}).
     *
     * @param factory la fabrique
     */
    public abstract void zoneShape(ZoneShape.Factory factory);

    /**
     * Déclare une règle d'exposition : ce que le froid, la chaleur, le vide ou le rayonnement font à un joueur ou à un
     * véhicule.
     *
     * @param rule la règle
     */
    public abstract void environmentRule(EnvironmentRule rule);

    /**
     * Déclare une protection : combinaison, blindage.
     *
     * @param protection la protection
     */
    public abstract void environmentProtection(EnvironmentProtection protection);

    /**
     * Déclare un gaz que les créatures respirent (l'oxygène d'un mod). Le moteur n'en connaît aucun : tant que rien
     * n'est déclaré, ici ou dans le réglage {@code environment.breath.gases}, seule la pression totale compte.
     *
     * @param gas le gaz, tel qu'il est nommé dans les compositions
     */
    public abstract void breathableGas(Id gas);

    /**
     * Déclare une règle du souffle : qui respire, quoi, et à partir de quelle pression.
     *
     * @param rule la règle
     */
    public abstract void breathRule(fr.eriniumgroup.space.api.environment.BreathRule rule);

    /**
     * Déclare une loi du jour et de la nuit, choisie par {@code environment.laws.temperature}.
     *
     * @param id  son identifiant
     * @param law la loi
     */
    public abstract void temperatureLaw(Id id, fr.eriniumgroup.space.api.environment.TemperatureLaw law);

    /**
     * Déclare une loi du soleil, choisie par {@code environment.laws.sunlight} : la latitude, par exemple.
     *
     * @param id  son identifiant
     * @param law la loi
     */
    public abstract void sunlightLaw(Id id, fr.eriniumgroup.space.api.environment.SunlightLaw law);

    /**
     * Déclare une loi des étoiles qui éclairent, choisie par {@code environment.laws.starlight}.
     *
     * @param id  son identifiant
     * @param law la loi
     */
    public abstract void starlightLaw(Id id, fr.eriniumgroup.space.api.environment.StarlightLaw law);

    /**
     * Déclare une loi de fuite des volumes percés, choisie par {@code environment.laws.leak}.
     *
     * @param id  son identifiant
     * @param law la loi
     */
    public abstract void leakLaw(Id id, fr.eriniumgroup.space.api.environment.LeakLaw law);

    /**
     * Déclare une règle de remplissage des volumes rebouchés, choisie par {@code environment.laws.refill}.
     *
     * @param id   son identifiant
     * @param rule la règle
     */
    public abstract void refillRule(Id id, fr.eriniumgroup.space.api.environment.RefillRule rule);

    /**
     * Déclare un danger d'un mod, relevé comme ceux du moteur.
     *
     * @param hazard le danger
     * @param source son intensité pour un sujet
     * @throws IllegalArgumentException si c'est un des quatre du moteur, ou un déjà déclaré
     */
    public abstract void hazard(fr.eriniumgroup.space.api.environment.Hazard hazard,
            fr.eriniumgroup.space.api.environment.HazardSource source);

    /**
     * Désigne des créatures, autres que les joueurs, que le moteur expose aux dangers comme eux. Demandé souvent : rapide,
     * sans effet de bord.
     *
     * @param id      l'identifiant de cette désignation
     * @param exposed vrai pour une créature à exposer
     */
    public abstract void exposedEntities(Id id,
            java.util.function.Predicate<net.minecraft.world.entity.LivingEntity> exposed);

    /**
     * Donne la pesanteur du lieu à des entités non vivantes d'un mod (ou à des bateaux, des wagonnets) : celle que
     * Minecraft retire à leur vitesse verticale à chaque tick, en blocs par tick au carré (0,04 pour un objet ou un
     * bateau, 0,05 pour une flèche). Le serveur et les clients la corrigent ensuite comme celle des objets ; dans l'eau
     * ou la lave, seules celles qui n'y flottent pas le sont. L'étiquette {@code eriniumspace:falls} vaut 0,04.
     *
     * @param id   l'identifiant de cette désignation
     * @param pull la traction de Minecraft sur cette entité, 0 ou moins pour celles qui ne sont pas concernées ;
     *             demandée à l'entrée de l'entité dans un monde, sur le serveur et le client : sans effet de bord
     */
    public abstract void fallingEntities(Id id,
            java.util.function.ToDoubleFunction<net.minecraft.world.entity.Entity> pull);

    /**
     * Donne à un espace de noms son propre quota de météorites en vol : celles dont le genre
     * ({@code MeteorSpec.kind}) est dans cet espace ne comptent plus dans {@code meteors.maxActive}, seulement dans ce
     * quota. {@code meteors.maxActive} à 0 arrête tout de même toutes les météorites ; la limite par lieu
     * ({@code meteors.maxPerChunkRadius}) vaut pour tous.
     *
     * @param namespace l'espace de noms, en général l'identifiant du mod
     * @param max       le plus de météorites en vol à la fois, {@code Integer.MAX_VALUE} pour sans limite, 0 pour aucune
     * @throws IllegalArgumentException si l'espace de noms n'en est pas un ou si {@code max} est négatif
     */
    public abstract void meteorQuota(String namespace, int max);

    /**
     * Le même pour les événements : ceux dont le type est dans cet espace de noms ne comptent plus dans
     * {@code events.maxActive}, seulement dans ce quota.
     *
     * @param namespace l'espace de noms des types
     * @param max       le plus d'événements en cours à la fois, {@code Integer.MAX_VALUE} pour sans limite, 0 pour aucun
     * @throws IllegalArgumentException si l'espace de noms n'en est pas un ou si {@code max} est négatif
     */
    public abstract void eventQuota(String namespace, int max);

    /**
     * Pose un réglage du moteur pour tout le serveur, avant qu'il ne démarre : il passe avant le fichier du serveur, qui
     * n'est pas modifié. Voir {@link fr.eriniumgroup.space.api.settings.SettingsService}. Deux mods qui posent le même
     * réglage : le dernier l'emporte, et le journal le dit.
     *
     * @param path  la clé, comme dans {@code docs/CONFIGURATION.md}
     * @param value la valeur
     * @throws IllegalArgumentException si la clé n'existe pas ou si la valeur ne lui convient pas
     */
    public abstract void setting(String path, Object value);

    /**
     * Pose un réglage du moteur pour un seul monde.
     *
     * @param path      la clé, d'un réglage par lieu
     * @param dimension le monde
     * @param value     la valeur
     * @throws IllegalArgumentException si la clé n'existe pas, ne vaut pas par lieu, ou si la valeur ne lui convient pas
     */
    public abstract void setting(String path, Id dimension, Object value);

    /**
     * Les déclarations faites ici prennent la place de celles du même identifiant, d'un autre mod ou du moteur, que
     * celles-ci soient faites avant ou après, à cette occasion seulement. De deux remplacements d'un même identifiant,
     * le dernier l'emporte : ordonner les mods avec {@code ordering} dans {@code mods.toml}. Le journal nomme ce qui est
     * remplacé. Les fichiers ({@code eriniumspace:files}) sont ouverts par le moteur et ne se remplacent pas : nommer
     * un autre support dans {@code storage.backend}.
     *
     * @param declarations les appels à cet événement
     */
    public abstract void replacing(Runnable declarations);

    /**
     * Garde le moteur éveillé même si aucun mod ni data pack ne déclare rien : un mod qui ne se sert que de l'API en
     * cours de jeu. Le réglage {@code keepAwake} fait de même.
     */
    public abstract void keepAwake();
}
