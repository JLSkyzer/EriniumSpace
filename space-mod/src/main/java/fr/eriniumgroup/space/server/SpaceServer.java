package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.core.Notice;
import net.minecraftforge.event.level.ChunkEvent;
import fr.eriniumgroup.space.config.SettingOverrides;
import java.util.Map;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.fleet.Passage;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.clock.ClockPolicy;
import fr.eriniumgroup.space.api.event.BodyRemoveEvent;
import fr.eriniumgroup.space.api.event.UniverseChangedEvent;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.sectors.SectorFiller;
import fr.eriniumgroup.space.api.sectors.SectorPriority;
import fr.eriniumgroup.space.api.storage.StorageBackendFactory;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.dimensions.DimensionRegistry;
import fr.eriniumgroup.space.core.sectors.WorkBudget;
import fr.eriniumgroup.space.core.simulation.LiveUniverse;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.core.storage.CommitHook;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.StorageBackend;
import fr.eriniumgroup.space.core.universe.BodyLayers;
import fr.eriniumgroup.space.core.universe.MotionCache;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingBreatheEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.level.SleepFinishedTimeEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Relie l'univers du cœur à la vie du serveur. Une seule instance, présente seulement si le moteur tourne : il dort
 * tant qu'aucun mod ne déclare rien et qu'aucun data pack n'a de fichier pour lui.
 */
public final class SpaceServer {
    private static final LevelResource DIRECTORY = new LevelResource(EriniumSpace.ID);

    private static volatile SpaceServer current;
    private static volatile boolean dormant;

    private final MinecraftServer server;
    private final SpaceSimulation simulation;
    private final ExecutorService background;
    private final LiveUniverse universe;
    private final ApiImpl api;
    private final OwnershipImpl ownership;
    private ObjectServiceImpl objects;
    private final Places places;
    private final MotionCache laws;
    private IndexFeeder feeder;
    private SpatialServiceImpl spatial;
    private IntegrityServiceImpl integrity;
    private long spatialNanos;
    private final Transits transits;
    private VesselServiceImpl vessels;
    private final Atmospheres atmospheres;
    private final RegionServiceImpl regions;
    private EventServiceImpl events;
    private final RegionMirrors mirrors;
    private final Viewpoints viewpoints;
    private final Visibility visibility;
    private final ClientRequests requests;
    private final Levels levels;
    private final DimensionServiceImpl dimensions;
    private final ChunkHolds holds;
    private final StructureLocks structureLocks = new StructureLocks();
    private final fr.eriniumgroup.space.server.structures.StructureServiceImpl structures;
    private final long universeSeed;
    private Procedural procedural;
    private final Surfaces surfaces;
    private final EnvironmentServiceImpl environment;
    private SpaceWeatherServiceImpl weather;
    private ZoneServiceImpl zones;
    private VolumeServiceImpl volumes;
    private SectorServiceImpl sectors;
    /** Le travail de l'espace qu'aucun monde ne porte : ce qui ne tient pas dans un tick attend le suivant. */
    private final WorkBudget<SectorPriority> work = new WorkBudget<>(SectorPriority.class, System::nanoTime,
            SpaceServer::workFailed);
    private final Collisions collisions;
    private EnvironmentEffects effects;
    private final MeteorServiceImpl meteors;
    private long effectsNanos;
    private long levelsNanos;
    private long levelsCalls;
    private int ticks;
    private long tickNanos;
    private double averageTickMillis;
    private Flights flights;
    private final Stretches stretches;
    private AxionEnvironments axionEnvironments;
    private Passages passages;
    private final GroundWatch ground = new GroundWatch(this);
    private final DiskSync disk = new DiskSync(this);
    private static final SectionWatch SECTIONS = new SectionWatch();
    private long flightNanos;
    private double averageFlightMillis;

    private SpaceServer(MinecraftServer server, SpaceSimulation simulation, ExecutorService background) {
        this.server = server;
        this.simulation = simulation;
        this.background = background;
        // Avant tout ce qui lit la graine (événements, astres engendrés) : un monde neuf prend celle du réglage.
        this.universeSeed = simulation.worldSeed(Procedural.wantedSeed());
        Procedural.wantedSeed().ifPresent(wanted -> {
            if (wanted != universeSeed) {
                EriniumSpace.LOGGER.warn("Space: universe.seed is ignored, this world was created with another seed");
            }
        });
        Definitions.Data data = Definitions.data();
        BodyLayers layers = EriniumSpace.registrations().layers();
        layers.data(data.systems(), data.bodies());
        this.universe = new LiveUniverse(EriniumSpace.registrations().motions(),
                EriniumSpace.registrations().loader(), simulation.store(), layers, new UniverseHooks());
        // Une seconde fois pour les versions des composants des data packs.
        universe.data(data.systems(), data.bodies(), data.componentVersions());
        publish(universe.universe());
        this.api = new ApiImpl(this);
        this.ownership = new OwnershipImpl(this);
        this.places = new Places(this);
        // Avant tout ce qui range des choses : chaque registre lui dit ce qui change.
        this.laws = new MotionCache(EriniumSpace.registrations().motions());
        this.feeder = new IndexFeeder(this, laws, RepeatedFailures.REAL_MILLIS);
        this.spatial = new SpatialServiceImpl(this, feeder);
        // Avant tout ce qui peut retirer une chose : ses points s'en vont avec elle.
        this.integrity = new IntegrityServiceImpl(this, EriniumSpace.registrations());
        simulation.store().carrying(work -> integrity.carried(work));
        this.transits = new Transits(server);
        this.atmospheres = new Atmospheres(this);
        this.vessels = new VesselServiceImpl(this);
        this.objects = new ObjectServiceImpl(this);
        this.regions = new RegionServiceImpl(this);
        this.events = new EventServiceImpl(this);
        this.mirrors = new RegionMirrors(this, background);
        this.viewpoints = new Viewpoints(this);
        this.visibility = new Visibility(this);
        this.requests = new ClientRequests(this);
        this.passages = new Passages(this);
        // Avant les vols : un monde de vol reçoit son environnement dès que sa zone est posée.
        this.axionEnvironments = new AxionEnvironments(this);
        this.flights = new Flights(this);
        this.stretches = new Stretches(this);
        this.meteors = new MeteorServiceImpl(this);
        // Avant les mondes : une prise relue y est reposée dès que son monde s'ouvre.
        this.holds = new ChunkHolds(this, server, simulation.store());
        this.structures = new fr.eriniumgroup.space.server.structures.StructureServiceImpl(server, api,
                simulation.store(), background, server.getWorldPath(DIRECTORY), structureLocks,
                type -> EriniumSpace.registrations().regionTypes.get(type).orElse(null));
        this.levels = new Levels(this, new DimensionRegistry(simulation.store()));
        this.dimensions = new DimensionServiceImpl(this, levels);
        // Avant le premier tick : les mondes que le moteur a créés se rouvrent, une création ou un retrait interrompus s'achèvent.
        guard("created worlds", dimensions::resume);
        // Une fois que tout ce dont on se sert existe : les cellules déjà réalisées sont refaites par leur générateur.
        this.procedural = new Procedural(this, universeSeed);
        this.surfaces = new Surfaces(this);
        // Avant les conditions, dont une couche lit l'activité des étoiles.
        this.weather = new SpaceWeatherServiceImpl(this);
        this.environment = new EnvironmentServiceImpl(this);
        this.zones = new ZoneServiceImpl(this);
        this.volumes = new VolumeServiceImpl(this);
        this.effects = new EnvironmentEffects(this);
        this.sectors = new SectorServiceImpl(this);
        // En dernier : elles regardent tout ce qui a une place.
        this.collisions = new Collisions(this);
    }

    /** Un travail déposé à chaque tick lève à chaque tick : le journal le dit une fois par minute et par rang. */
    private static void workFailed(SectorPriority rank, RuntimeException failure) {
        if (EriniumSpace.registrations().failures.toSay("a work of rank " + rank)) {
            EriniumSpace.LOGGER.error("Space: a work of rank {} failed and is dropped (said once a minute)", rank, failure);
        }
    }

    EnvironmentEffects effects() {
        return effects;
    }

    /** Comme un redémarrage pour ce qui s'applique aux êtres : tout est retiré, les doses relues de la sauvegarde. */
    public void restartEnvironmentEffects() {
        effects.stop();
        effects = new EnvironmentEffects(this);
    }

    /** Le temps que le dernier tick a passé à appliquer l'environnement, pour les mesures. */
    public long environmentEffectsNanos() {
        return effectsNanos;
    }

    /** Les entités vues par le dernier balayage des poids, pour les essais. */
    public int sweepVisits() {
        return effects.sweepVisits();
    }

    /** Vrai si les effets du milieu suivent encore cette entité, pour les essais. */
    public boolean environmentTracks(Entity entity) {
        return effects.tracks(entity);
    }

    /** Combien d'entités de ce monde les effets du milieu gardent, pour les essais. */
    public int environmentTracked(ServerLevel level) {
        return effects.tracked(level);
    }

    /** Les zones dont une recherche a regardé la place depuis le démarrage, pour les essais. */
    public long zonesExamined() {
        return zones.examined();
    }

    /** Combien de fois le journal a noté la panne de cette règle ou de cette protection, pour les essais. */
    public int effectReports(fr.eriniumgroup.space.core.Id who) {
        return effects.reports(who);
    }

    /** Le client de ce joueur veut, ou ne veut plus, connaître la pression autour de lui. */
    public void listenToPressure(ServerPlayer player, boolean pressure) {
        effects.listen(player, pressure);
    }

    /** Le client de ce joueur veut, ou ne veut plus, connaître les conditions autour de lui. */
    public void listenToEnvironment(ServerPlayer player, boolean environment) {
        effects.listenToEnvironment(player, environment);
    }

    /** Les mondes des surfaces d'astres : leur état, leur création à la demande, leur déchargement au repos. */
    Surfaces surfaces() {
        return surfaces;
    }

    /** La graine de l'univers, dont celles des surfaces se déduisent. */
    long universeSeed() {
        return universeSeed;
    }

    Procedural procedural() {
        return procedural;
    }

    /** Comme un redémarrage pour l'univers procédural : la file est oubliée, les cellules retenues sont refaites. */
    public void restartProcedural() {
        procedural.close();
        procedural = new Procedural(this, universeSeed);
    }

    /** Les cellules dont le générateur a levé depuis le démarrage, pour les essais. */
    public java.util.Set<fr.eriniumgroup.space.core.generation.GalaxyCell> proceduralFailures() {
        return procedural.failedCells();
    }

    DimensionServiceImpl dimensions() {
        return dimensions;
    }

    /** Comme un démarrage pour les mondes créés par le moteur : ceux qui devraient être ouverts le sont, les reprises s'achèvent. */
    public void restartDimensions() {
        dimensions.resume();
    }

    Levels levels() {
        return levels;
    }

    /** Microsecondes que le jour et la météo des mondes ont pris par tick depuis le dernier appel ; remet le compte à zéro. */
    public double takeLevelsMicros() {
        double micros = levelsCalls == 0 ? 0 : levelsNanos / 1000.0 / levelsCalls;
        levelsNanos = 0;
        levelsCalls = 0;
        return micros;
    }

    /** Les mondes que le moteur connaît, tels qu'ils sont gardés, pour les essais. */
    public DimensionRegistry dimensionRecords() {
        return levels.registry();
    }

    /** Comme un redémarrage pour le jour et la météo des mondes : leurs données reprennent leur enregistrement. */
    public void restartLevels() {
        levels.restart();
    }

    /** Change la graine d'un monde pour le prochain démarrage : refusé s'il a déjà du terrain. */
    public void setDimensionSeed(net.minecraft.resources.ResourceKey<Level> key, long seed) {
        levels.setSeed(key, seed, false);
    }

    RegionMirrors mirrors() {
        return mirrors;
    }

    Viewpoints viewpoints() {
        return viewpoints;
    }

    Visibility visibility() {
        return visibility;
    }

    /** Envoie à ce joueur ce qui a changé pour lui, sans attendre le prochain envoi. */
    public void syncView(ServerPlayer player) {
        visibility.sync(player);
    }

    /** Oublie ce que ce joueur a reçu : le prochain envoi reprend tout. */
    public void forgetView(ServerPlayer player) {
        visibility.forget(player.getUUID());
    }

    /** Une demande venue du client de ce joueur, telle que reçue. */
    public void handleRequest(ServerPlayer player, byte[] request) {
        requests.handle(player, request);
    }

    /** Un morceau d'une demande trop grosse pour un paquet. */
    public void handleRequestPart(ServerPlayer player, int sequence, int index, int count, byte[] bytes) {
        requests.part(player, sequence, index, count, bytes);
    }

    RegionServiceImpl regions() {
        return regions;
    }

    EventServiceImpl events() {
        return events;
    }

    /** Comme un redémarrage pour les événements : relus de la sauvegarde, avec leurs enchaînements et scénarios. */
    public void restartEvents() {
        events = new EventServiceImpl(this);
    }

    /** Les enchaînements en attente, pour les essais. */
    public int pendingEventChains() {
        return events.pendingChains();
    }

    ObjectServiceImpl objects() {
        return objects;
    }

    /** Comme un redémarrage pour les objets libres : relus de la sauvegarde. */
    public void restartObjects() {
        objects = new ObjectServiceImpl(this);
        feeder.forget();
    }

    Places places() {
        return places;
    }

    VesselServiceImpl vessels() {
        return vessels;
    }

    Transits transits() {
        return transits;
    }

    Atmospheres atmospheres() {
        return atmospheres;
    }

    ChunkHolds holds() {
        return holds;
    }

    StructureLocks structureLocks() {
        return structureLocks;
    }

    fr.eriniumgroup.space.server.structures.StructureServiceImpl structures() {
        return structures;
    }

    MeteorServiceImpl meteors() {
        return meteors;
    }

    /** {@return ce que le dernier tick des météorites a coûté, et le plus long depuis la dernière remise à zéro, en ns} */
    public long[] meteorNanos() {
        return new long[] {meteors.tickNanos(), meteors.maxTickNanos()};
    }

    /** Remet à zéro le plus long tick des météorites. */
    public void resetMeteorMeasures() {
        meteors.resetMeasures();
    }

    /** {@return le plus de cratères en attente retentés dans un même tick depuis la remise à zéro} (essais) */
    public int meteorRetriesInOneTick() {
        return meteors.mostRetries();
    }

    /** {@return combien de météorites du moteur retiennent encore ce monde en mémoire} (essais) */
    public int meteorsHolding(net.minecraft.server.level.ServerLevel level) {
        return meteors.holding(level);
    }

    /** Le registre des chunks tenus : de quoi écrire une prise à la main, comme un arrêt brutal la laisserait. */
    public fr.eriniumgroup.space.core.holds.HoldLedger chunkLedger() {
        return holds.ledger();
    }

    /** Comme un démarrage pour les chunks tenus : le registre est relu et tous les billets sont reposés. */
    public void restartHolds() {
        holds.restart();
    }

    /**
     * Fait juger les billets du moteur au chargement de chaque monde (voir {@code ChunkHolds.validate}). Une fois, quand
     * le mod s'installe ; public pour qu'un essai qui remplace le rappel de Forge puisse le remettre.
     */
    public static void registerChunkValidation() {
        ForgeChunkManager.setForcedChunkLoadingCallback(EriniumSpace.ID, ChunkHolds::validate);
    }

    /** Comme un redémarrage pour les véhicules : relus de la sauvegarde, sans corps en mémoire. Pour les essais. */
    public void restartVessels() {
        vessels = new VesselServiceImpl(this);
    }

    /** Repart de zéro pour les véhicules en vol, comme après un redémarrage : ce qui est tenu en mémoire est oublié. */
    public void restartFlights() {
        flights = new Flights(this);
    }

    AxionEnvironments axionEnvironments() {
        return axionEnvironments;
    }

    /** Ce qu'AxionEngine porte des zones d'environnement de ce monde, pour les essais. */
    public fr.eriniumgroup.space.bridge.axion.EnvironmentPush.Status axionEnvironment(ServerLevel level) {
        return axionEnvironments.status(level);
    }

    /** {@return ticks, nanosecondes et calculs de la pesanteur radiale depuis le démarrage, pour les essais} */
    public long[] axionRadialCost() {
        return axionEnvironments.radialCost();
    }

    /** {@return la pesanteur radiale que reçoit ce véhicule, pour les essais} */
    public Optional<fr.eriniumgroup.space.bridge.axion.EnvironmentPush.Radial> axionRadialPull(UUID vessel) {
        return axionEnvironments.radialPull(vessel);
    }

    /** Comme un redémarrage pour ce qui a été donné à AxionEngine : ce qui est tenu en mémoire est oublié. */
    public void restartAxionEnvironment() {
        axionEnvironments = new AxionEnvironments(this);
    }

    /** Le temps moyen d'un tick des véhicules en vol, sur la dernière seconde. */
    public double flightTickMillis() {
        return averageFlightMillis;
    }

    Passages passages() {
        return passages;
    }

    /** {@return ce que la note de passage de ce véhicule lui promet, pour les essais} */
    public Optional<VesselState> passagePending(UUID vessel) {
        return vessels.passageNote(vessel).map(Passage::arrival);
    }

    /** Écrit la note d'un passage comme si le serveur s'était arrêté au milieu, pour les essais. */
    public void forcePassageNote(UUID vessel, VesselState departure, VesselState.Flying arrival, Id from) {
        // Comme passTo : le véhicule a déjà l'état d'arrivée quand la note s'écrit.
        vessels.setState(vessel, arrival);
        vessels.notePassage(vessel, new Passage(departure, arrival, from, arrival.at(), Map.of()));
    }

    /**
     * Écrit les notes d'un passage à deux comme si le serveur s'était arrêté au milieu, pour les essais : le meneur va à
     * l'état donné, son partenaire à la même chose à la place dite, et un lien les tient.
     */
    public void forceConvoyNote(UUID leader, UUID follower, String socket, String otherSocket,
            VesselState.Flying arrival, fr.eriniumgroup.space.core.coordinates.WorldPos beside, Id from) {
        VesselState departure = vessels.record(leader).orElseThrow().state();
        VesselState other = vessels.record(follower).orElseThrow().state();
        VesselState.Flying next = new VesselState.Flying(arrival.around(), arrival.offset(), arrival.orientation(),
                arrival.velocity(), beside);
        vessels.noteConvoy(leader, new fr.eriniumgroup.space.core.fleet.Convoy(java.util.List.of(follower), java.util.Map.of(),
                java.util.List.of(new fr.eriniumgroup.space.core.fleet.Convoy.Tie(leader, socket, follower, otherSocket))));
        vessels.setState(leader, arrival);
        vessels.notePassage(leader, new Passage(departure, arrival, from, arrival.at(), java.util.Map.of()));
        vessels.setState(follower, next);
        vessels.notePassage(follower, new Passage(other, next, from, beside, java.util.Map.of()));
    }

    /** Vrai tant que l'engin de ce véhicule est entre deux mondes, pour les essais. */
    public boolean passageRunning(UUID vessel) {
        return passages.passing(vessel);
    }

    /** Vrai si la note de ce véhicule attend la sauvegarde des mondes avant de s'effacer, pour les essais. */
    public boolean passageAwaitsSave(UUID vessel) {
        return passages.awaitingSave(vessel);
    }

    /** Sauvegarde tous les mondes comme le fait la sauvegarde automatique, pour les essais. */
    public void saveWorlds() {
        server.saveAllChunks(true, false, true);
    }

    /** Oublie les passages en cours, comme un redémarrage : ne restent que les notes. */
    public void restartPassages() {
        passages = new Passages(this);
    }

    Flights flights() {
        return flights;
    }

    /** Les lois déjà lues, une par chose. */
    MotionCache laws() {
        return laws;
    }

    IndexFeeder feeder() {
        return feeder;
    }

    SpatialServiceImpl spatial() {
        return spatial;
    }

    /** Comme un redémarrage pour les recherches dans l'espace : {@code spatial.index} est relu, rien n'est rangé. */
    public void restartSpatial() {
        restartSpatial(RepeatedFailures.REAL_MILLIS);
    }

    /** Le même, avec l'heure réelle que donne un essai : elle dit quand reprendre ce qu'un mod n'a pas su répondre. */
    public void restartSpatial(LongSupplier millis) {
        feeder = new IndexFeeder(this, laws, millis);
        spatial = new SpatialServiceImpl(this, feeder);
        collisions.forget();
    }

    /** Combien de choses sont rangées pour les recherches ; zéro tant que personne n'a cherché, ou sans moteur. */
    public static int spatialSize() {
        SpaceServer space = current;
        return space == null ? 0 : space.feeder.size();
    }

    /** Ce que les recherches ont demandé depuis le démarrage : places, repères et mesures, pour les essais. */
    public long spatialWork() {
        return feeder.work();
    }

    /** Ce qu'a coûté le dernier entretien de l'index, en nanosecondes. */
    public long spatialNanos() {
        return spatialNanos;
    }

    IntegrityServiceImpl integrity() {
        return integrity;
    }

    /** Comme un redémarrage pour les points des choses : relus de la sauvegarde. */
    public void restartIntegrity() {
        integrity = new IntegrityServiceImpl(this, EriniumSpace.registrations());
    }

    ZoneServiceImpl zones() {
        return zones;
    }

    /** Comme un redémarrage pour les zones : relues de la sauvegarde, personne n'est encore dedans. */
    public void restartZones() {
        zones = new ZoneServiceImpl(this);
        feeder.forget();
        volumes = new VolumeServiceImpl(this);
    }

    /** Un relevé des occupants sans attendre son tick, pour les essais. */
    public void sampleZones() {
        zones.sample();
    }

    /** Ce qui ne va pas avec les zones sauvegardées, pour les essais et {@code /space check}. */
    public java.util.List<Notice> zoneProblems() {
        return zones.problems();
    }

    WorkBudget<SectorPriority> work() {
        return work;
    }

    /** Dépose un travail comme le font les secteurs et les chocs, pour les essais. */
    public void submitWork(SectorPriority rank, Runnable job) {
        work.submit(rank, job);
    }

    /** {@return combien de travaux attendent, pour les essais} */
    public int workWaiting() {
        return work.waiting();
    }

    /** Ce qui se rencontre dans l'espace ; {@code null} tant que le serveur se construit. */
    @Nullable
    Collisions collisions() {
        return collisions;
    }

    /**
     * {@return combien de choses guettent, combien sont suivies, combien de paires sont gardées, combien de recherches ont
     * été faites et de paires jugées depuis le démarrage, et combien de profils attendent d'être lus} Pour les essais.
     */
    public long[] collisionCounts() {
        return collisions.counts();
    }

    /** {@return tout ce que les chocs ont demandé depuis le démarrage, voir {@link #collisionCounts}} Zéro sans moteur. */
    public static long collisionWork() {
        SpaceServer space = current;
        return space == null ? 0 : Arrays.stream(space.collisions.counts()).sum();
    }

    /** Vrai si ces deux choses sont deux engins qu'AxionEngine tient au même endroit, pour les essais. */
    public boolean collidePhysically(fr.eriniumgroup.space.core.motion.Ref one, fr.eriniumgroup.space.core.motion.Ref other) {
        return collisions.physical(one, other);
    }

    SectorServiceImpl sectors() {
        return sectors;
    }

    /** Comme un redémarrage pour les secteurs : relus de la sauvegarde, personne ne les réveille encore. */
    public void restartSectors() {
        sectors.stop();
        sectors = new SectorServiceImpl(this);
    }

    /** Le même, avec la sauvegarde et les remplisseurs que donne un essai : aucun, comme dans un monde qui ne s'en sert pas. */
    public void restartSectors(Records saved, java.util.Collection<SectorFiller> fillers) {
        sectors.stop();
        sectors = new SectorServiceImpl(this, saved, fillers);
    }

    /**
     * Le même, avec la sauvegarde du serveur et ce que les secteurs font au plus en un tick, pour les essais.
     *
     * @param perTick les secteurs demandés à un mod, et les choses regardées pour en reprendre
     */
    public void restartSectors(int perTick) {
        sectors.stop();
        sectors = new SectorServiceImpl(this, perTick);
    }

    /** Combien de choses la reprise des secteurs a regardées depuis leur démarrage, pour les essais. */
    public long reclaimLooked() {
        return sectors.reclaimLooked();
    }

    /** Cherche les secteurs à reprendre sans attendre la prochaine fois, pour les essais. */
    public void reclaimSectors() {
        sectors.reclaimNow();
    }

    /** Combien de secteurs sont surveillés parce que quelqu'un s'y tient ; zéro sans moteur, pour les essais. */
    public static int sectorsWatched() {
        SpaceServer space = current;
        return space == null ? 0 : space.sectors.watched();
    }

    VolumeServiceImpl volumes() {
        return volumes;
    }

    /** Combien de fois les contrôles ont balayé ce volume depuis le démarrage, pour les essais. */
    public long volumeScans(java.util.UUID volume) {
        return volumes.scans(volume);
    }

    EnvironmentServiceImpl environment() {
        return environment;
    }

    SpaceWeatherServiceImpl weather() {
        return weather;
    }

    /** Comme un redémarrage pour la météo de l'espace : les orages sont relus de la sauvegarde, rien d'autre gardé. */
    public void restartWeather() {
        weather = new SpaceWeatherServiceImpl(this);
        environment.invalidate();
    }

    /** Combien de fois le journal a noté la panne de cette couche d'environnement, pour les essais. */
    public int environmentReports(fr.eriniumgroup.space.core.Id layer) {
        return environment.reports(layer);
    }

    /** Termine sans attendre le prochain tour les trajets dont l'heure est passée. */
    public void finishTrips() {
        vessels.tickTrips(true);
    }

    OwnershipImpl ownership() {
        return ownership;
    }

    /** Vrai si cet opérateur passe outre les droits, avant ce qu'en dit le type de la chose visée. */
    boolean operatorBypass(ServerPlayer player) {
        return ownership.bypasses(player);
    }

    /** Vrai si cet opérateur passe outre les règles de cette région ; un type absent ne l'empêche pas. */
    boolean operatorBypass(ServerPlayer player, Region region) {
        if (!operatorBypass(player)) {
            return false;
        }
        RegionType type = EriniumSpace.registrations().regionTypes.get(region.type()).orElse(null);
        return type == null || ModCalls.allows("operator rule of " + region.type(),
                () -> type.operatorsBypass(player, region));
    }

    /** {@code null} quand le moteur dort, est coupé ou n'a pas pu ouvrir ses données. */
    @Nullable
    public static SpaceServer get() {
        return current;
    }

    /** Vrai si le dernier serveur démarré n'avait rien à faire tourner. */
    public static boolean dormant() {
        return dormant;
    }

    /** Les services d'un serveur, pour {@code SpaceApi}. */
    public static Optional<SpaceService> service(MinecraftServer server) {
        SpaceServer space = current;
        return space == null || space.server != server ? Optional.empty() : Optional.of(space.api);
    }

    MinecraftServer server() {
        return server;
    }

    LiveUniverse universe() {
        return universe;
    }

    void dataReloaded(Definitions.Data data) {
        surfaces.dataReloaded();
        universe.data(data.systems(), data.bodies(), data.componentVersions());
        // Les fichiers écartés ou les composants gardés ont pu changer même si l'univers est le même.
        publish(universe.universe());
        zones.dataReloaded();
        feeder.forget();
    }

    /** Pose l'heure : la sauvegarde, les clients et les événements la suivent. */
    void setTime(double time) {
        if (collisions.asking()) {
            throw new IllegalStateException("the time cannot be set from here: the engine is asking where things are and what "
                    + "they are made of");
        }
        double before = simulation.clock().time();
        // Ce qui n'était pas encore jugé l'est avec l'heure d'avant ; un lot abandonné la rend, et c'est un autre saut.
        collisions.catchUp();
        integrity.catchUp();
        simulation.store().onRollback(() -> collisions.timeSet());
        simulation.store().batch(false, () -> {
            simulation.setTime(time, System.currentTimeMillis());
            if (time < before) {
                integrity.shift(time - before);
            }
        });
        collisions.timeSet();
        events.timeSet(time);
        SpaceNetwork.broadcastClock(simulation.clock().time(), simulation.clock().rate());
        MinecraftForge.EVENT_BUS.post(new fr.eriniumgroup.space.api.event.UniverseTimeSetEvent(before, time));
    }

    void setTimeRate(double rate) {
        simulation.setTimeRate(rate, System.currentTimeMillis());
        SpaceNetwork.broadcastClock(simulation.clock().time(), simulation.clock().rate());
    }

    private void publish(fr.eriniumgroup.space.core.bodies.Universe snapshot) {
        Definitions.publish(snapshot, universe.problems());
    }

    /** Ce que le cœur demande au moteur quand un astre ou un système change. */
    private final class UniverseHooks implements LiveUniverse.Hooks {
        @Override
        public Optional<Boolean> beforeRemove(fr.eriniumgroup.space.core.bodies.Body body, boolean reattach) {
            BodyRemoveEvent event = new BodyRemoveEvent(body,
                    reattach ? RemovalPolicy.REATTACH_TO_PARENT : RemovalPolicy.REFUSE);
            return MinecraftForge.EVENT_BUS.post(event) ? Optional.empty()
                    : Optional.of(event.policy() == RemovalPolicy.REATTACH_TO_PARENT);
        }

        @Override
        public boolean inUse(Id body) {
            // Les régions, véhicules et objets ne savent pas perdre leur repère.
            return regions.refersTo(body) || vessels.refersTo(body) || objects.refersTo(body);
        }

        @Override
        public void changed(fr.eriniumgroup.space.core.bodies.Universe snapshot, Universes.Changes changes) {
            publish(snapshot);
            // Le premier univers se lit avant que quoi que ce soit n'existe pour le chercher.
            if (collisions != null) {
                collisions.universeChanged(snapshot);
            }
            if (feeder != null) {
                feeder.universeChanged(changes);
            }
            // Un auditeur qui lève ne doit ni défaire le changement ni arrêter le serveur.
            guard("universe listeners", () -> MinecraftForge.EVENT_BUS.post(new UniverseChangedEvent(snapshot,
                    changes.added(), changes.removed(), changes.changed())));
        }

        @Override
        public void restored(fr.eriniumgroup.space.core.bodies.Universe snapshot) {
            publish(snapshot);
            if (feeder != null) {
                feeder.forget();
            }
        }

        @Override
        public void problem(Notice notice) {
            EriniumSpace.LOGGER.error("Space universe: {}", notice.text());
        }

        @Override
        public double time() {
            return simulation.clock().time();
        }
    }

    public SpaceSimulation simulation() {
        return simulation;
    }

    /** Un défaut de l'espace (disque plein, fichier verrouillé, pack incomplet) ne doit pas faire tomber le serveur. */
    public static void guard(String what, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Space: {} failed", what, e);
        }
    }

    public double averageTickMillis() {
        return averageTickMillis;
    }

    public CompletableFuture<Path> backup() {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return simulation.backup(System.currentTimeMillis());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, background);
    }

    /** {@return les chunks dont les sections sont surveillées et la durée de la dernière comparaison, en nanosecondes} */
    public static long[] sectionSweepCost() {
        return SECTIONS.cost();
    }

    /** {@return les journaux de constructions finies qui attendent ce monde} */
    Set<UUID> awaitingJobs(Id dimension) {
        return structures == null ? Set.of() : structures.awaiting(dimension);
    }

    /** {@return les notes de passage qui attendent ce monde} */
    Map<UUID, Set<Id>> awaitingNotes(Id dimension) {
        return passages.awaiting(dimension);
    }

    /** Ce monde est sur le disque : ce qui l'attendait à ce moment-là est clos. */
    void onDisk(Id dimension, Set<UUID> jobs, Map<UUID, Set<Id>> notes) {
        guard("passage notes", () -> passages.saved(dimension, notes));
        guard("structure journals", () -> {
            if (structures != null) {
                structures.saved(dimension, jobs);
            }
        });
    }

    private void tick() {
        long start = System.nanoTime();
        // Les mondes demandés pendant le tick qui finit : la liste des mondes de Minecraft n'est plus parcourue.
        guard("world lifecycle", dimensions::runDeferred);
        guard("chunk holds", holds::tick);
        guard("structure jobs", structures::tick);
        // Après les travaux : un journal fini à ce tick attend la prochaine sauvegarde.
        guard("disk writes", disk::tick);
        guard("procedural universe", () -> procedural.tick(ticks));
        guard("surfaces", () -> surfaces.tick(ticks));
        guard("storage", () -> simulation.tick(0.05));
        long sorting = System.nanoTime();
        guard("searches in space", feeder::tick);
        spatialNanos = System.nanoTime() - sorting;
        guard("world time and weather", () -> {
            long began = System.nanoTime();
            levels.tick(server.getTickCount());
            levelsNanos += System.nanoTime() - began;
            levelsCalls++;
        });
        transits.tick();
        int trips = SpaceConfig.TRIP_CHECK_TICKS.get();
        if (ticks % trips == 0) {
            // Une destination disparue n'est cherchée qu'un tour sur vingt : c'est plus cher.
            guard("trips", () -> vessels.tickTrips(ticks / trips % 20 == 0));
        }
        if (ticks % SpaceConfig.VESSEL_WATCH_TICKS.get() == 0) {
            guard("vessel bodies", vessels::tickBodies);
            guard("passages", () -> passages.tick());
            guard("ground watch", ground::tick);
            guard("atmospheres", atmospheres::tick);
        }
        long before = System.nanoTime();
        guard("flights", () -> flights.tick());
        guard("arrival velocities", passages::repeatMotions);
        flightNanos += System.nanoTime() - before;
        // Après les vols et les passages : un engin qui vient de quitter la surface la perd dans le même tick.
        guard("altitude stretch", stretches::tick);
        // Après les vols : la pesanteur d'un astre suit la place que le tick vient de donner à chaque engin.
        guard("AxionEngine environment", () -> axionEnvironments.tick(ticks));
        guard("vessel seats", vessels::tickSeats);
        if (ticks % trips == 0) {
            guard("region confinement", regions::recall);
        }
        guard("cell erasing", regions::erase);
        guard("volumes", volumes::tick);
        if (ticks % SpaceConfig.ENVIRONMENT_SAMPLE_TICKS.get() == 0) {
            guard("zones", zones::sample);
        }
        long applying = System.nanoTime();
        guard("environment effects", () -> effects.tick());
        effectsNanos = System.nanoTime() - applying;
        if (ticks % SpaceConfig.MINIATURE_TICKS.get() == 0) {
            guard("region miniatures", mirrors::refresh);
        }
        if (ticks % SpaceConfig.EVENT_CHECK_TICKS.get() == 0) {
            guard("space events", events::tick);
        }
        if (ticks % 20 == 0) {
            requests.tick();
        }
        // Après les événements, qui peuvent en lancer, et après les vols : les engins sont à leur place.
        guard("meteors", meteors::tick);
        // Après tout ce qui bouge et tout ce qui peut demander du travail.
        guard("sectors", sectors::tick);
        guard("collisions", () -> collisions.tick());
        if (ticks % SpaceConfig.VESSEL_WATCH_TICKS.get() == 0) {
            // Une fois relevé où sont les choses : ce qui finit est d'abord jugé jusque-là.
            guard("objects", objects::tick);
            guard("regions", regions::tick);
        }
        guard("abstract work", () -> work.run(SpaceConfig.SECTOR_NANOS_PER_TICK.get(),
                SpaceConfig.SECTOR_CLIMB_AFTER_TICKS.get()));
        guard("sector states", sectors::tell);
        // Ce qu'il a trouvé sans avoir le temps de le dire : un choc connu ne s'apprend pas un tick plus tard.
        guard("meetings", () -> collisions.tell());
        guard("points of the things", () -> integrity.tick());
        guard("client views", () -> visibility.tick(ticks));
        tickNanos += System.nanoTime() - start;
        ticks++;
        if (ticks % 20 == 0) {
            averageTickMillis = tickNanos / 20 / 1e6;
            tickNanos = 0;
            averageFlightMillis = flightNanos / 20 / 1e6;
            flightNanos = 0;
        }
        if (ticks % SpaceConfig.CLOCK_SYNC_TICKS.get() == 0) {
            SpaceNetwork.broadcastClock(simulation.clock().time(), simulation.clock().rate());
        }
        if (ticks % (SpaceConfig.FLUSH_SECONDS.get() * 20) == 0) {
            guard("flush", () -> simulation.saveLater(System.currentTimeMillis()));
        }
        int interval = SpaceConfig.BACKUP_INTERVAL_MINUTES.get();
        if (interval > 0 && simulation.canBackup() && ticks % (interval * 1200) == 0) {
            backup().whenComplete((path, error) -> {
                if (error != null) {
                    EriniumSpace.LOGGER.error("Space backup failed", error);
                }
            });
        }
    }

    private void save() {
        guard("parts of the craft", integrity::readParts);
        try {
            simulation.save(System.currentTimeMillis());
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Cannot save the space universe", e);
        }
    }

    public static final class Events {
        /** Le support ouvert avant que le monde ne soit chargé. */
        private StorageBackend backend;
        /** Les joueurs dont la sauvegarde nomme une dimension qui n'existe plus, le temps de leur connexion. */
        private final Set<UUID> displaced = new HashSet<>();

        @SubscribeEvent
        public void aboutToStart(ServerAboutToStartEvent event) {
            current = null;
            backend = null;
            dormant = false;
            // Rien ne doit rester du serveur d'avant : une graine de la table change le terrain d'un monde.
            LevelSeeds.install(Map.of());
            ChunkHolds.forget();
            // Les réglages sont lus : la protection s'abonne, même si le reste dort (rien n'est fermé sans régions).
            RegionProtection.subscribe();
            // Avant que le premier chunk se charge : ses sections sont alors suivies.
            BlockGuard.arm(EriniumSpace.registrations().regionTypes.all().stream().anyMatch(type ->
                    ModCalls.ask("guard of " + type.id(), false, type::guardsModChanges)
                            || ModCalls.ask("guard of " + type.id(), false, type::guardsNaturalChanges)));
            SECTIONS.arm(EriniumSpace.registrations().regionTypes.all().stream().anyMatch(type ->
                    ModCalls.ask("guard of " + type.id(), false, type::guardsModChanges)));
            if (!SpaceConfig.ENABLED.get()) {
                EriniumSpace.LOGGER.info("Erinium Space is disabled by configuration; saved data is left untouched");
                return;
            }
            if (!Definitions.declaredByData() && !EriniumSpace.registrations().any()
                    && !EriniumSpace.registrations().keptAwake() && !SpaceConfig.KEEP_AWAKE.get()) {
                dormant = true;
                EriniumSpace.LOGGER.info("Erinium Space sleeps: no mod or data pack declares anything for it");
                return;
            }
            backend = openBackend(event.getServer(), event.getServer().getWorldPath(DIRECTORY));
            if (backend != null) {
                // Avant les mondes : les engins relus avec eux ne doivent pas passer inaperçus.
                AxionBridge.follow();
                // Avant les mondes aussi : Minecraft lit la graine d'un monde pendant qu'il le construit.
                guard("world seeds", () -> Levels.installSeeds(Records.direct(backend)));
                // Un monde de data pack dont la surface donne une graine, s'il n'a pas déjà sa graine enregistrée.
                guard("surface seeds", () -> Surfaces.installSeeds(Definitions.data().bodies()));
                // Et avant eux, ce que le validateur de Forge doit savoir des chunks tenus : il passe avant le moteur.
                guard("chunk holds", () -> ChunkHolds.readEarly(Records.direct(backend)));
            }
        }

        /**
         * Un support nommé par la configuration qu'on ne trouve pas, ou qui refuse de s'ouvrir, empêche le serveur de
         * démarrer : se rabattre sur les fichiers ferait repartir de données vides. Des fichiers illisibles ne coupent
         * que l'espace.
         */
        @Nullable
        private static StorageBackend openBackend(MinecraftServer server, Path directory) {
            String chosen = SpaceConfig.STORAGE_BACKEND.get();
            Id id = Id.parse(chosen);
            if (Registrations.isFiles(id)) {
                try {
                    return RecordBackend.open(directory.resolve("data"), CommitHook.NONE, Events::damaged);
                } catch (IOException | RuntimeException e) {
                    EriniumSpace.LOGGER.error("Space features are off: cannot open {}", directory, e);
                    return null;
                }
            }
            StorageBackendFactory factory = EriniumSpace.registrations().storageBackends.get(id)
                    .orElseThrow(() -> new IllegalStateException("Erinium Space: the storage backend " + chosen
                            + " named by storage.backend is not registered; is its mod missing?"));
            try {
                Files.createDirectories(directory);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return Objects.requireNonNull(factory.open(server, directory), "storage backend " + chosen);
        }

        private static void damaged(Notice problem) {
            EriniumSpace.LOGGER.error("Space data: {}", problem);
        }

        @SubscribeEvent
        public void started(ServerStartedEvent event) {
            StorageBackend opened = backend;
            backend = null;
            if (opened == null) {
                return;
            }
            MinecraftServer server = event.getServer();
            Path directory = server.getWorldPath(DIRECTORY);
            ExecutorService background = Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "eriniumspace-io");
                thread.setDaemon(true);
                return thread;
            });
            try {
                SpaceSimulation simulation = SpaceSimulation.open(directory, settings(), System.currentTimeMillis(),
                        opened, background);
                simulation.onProblem(Events::damaged);
                simulation.onWriteFailure((failure, count) -> EriniumSpace.LOGGER.error(
                        "Space data could not be written ({} failure(s) so far), it is kept and retried", count,
                        failure));
                current = new SpaceServer(server, simulation, background);
                if (!AxionBridge.ready()) {
                    EriniumSpace.LOGGER.warn("AxionEngine is not running: the space keeps working, vehicles cannot be embodied");
                }
            } catch (IOException | RuntimeException e) {
                // Le monde doit se charger quand même : on coupe l'espace, sans rien effacer.
                current = null;
                ChunkHolds.forget();
                AxionBridge.unfollow();
                background.shutdown();
                EriniumSpace.LOGGER.error("Space features are off: cannot open {}", directory, e);
            }
        }

        private static SpaceSimulation.Settings settings() {
            Id chosen = Id.parse(SpaceConfig.CLOCK_POLICY.get());
            ClockPolicy policy = EriniumSpace.registrations().clockPolicies.get(chosen).orElse(null);
            if (policy == null) {
                EriniumSpace.LOGGER.error("No clock policy named {}, universe time runs as if never stopped", chosen);
            }
            return new SpaceSimulation.Settings(SpaceConfig.BACKUPS_KEPT.get(), SpaceConfig.MAX_CLOCK_RATE.get(),
                    policy == null ? SpaceSimulation.CatchUp.ELAPSED : policy::catchUp);
        }

        /** Un bloc cassé, par qui que ce soit : un volume autour est à revoir, au tick suivant. */
        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
        public void volumeBroke(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
            if (current != null && event.getLevel() instanceof ServerLevel level) {
                guard("volume change", () -> current.volumes.changed(level, event.getPos()));
            }
        }

        /** Un bloc posé, par qui que ce soit : de même. */
        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
        public void volumePlaced(net.minecraftforge.event.level.BlockEvent.EntityPlaceEvent event) {
            if (current != null && event.getLevel() instanceof ServerLevel level) {
                guard("volume change", () -> current.volumes.changed(level, event.getPos()));
            }
        }

        /**
         * Un piston va bouger, sans casser ni poser : un volume qu'il perce ou rebouche est à revoir, le mouvement fini
         * (deux ticks). Après tous les autres : un piston refusé ne bouge rien.
         */
        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
        public void volumePiston(net.minecraftforge.event.level.PistonEvent.Pre event) {
            if (current != null && SpaceConfig.VOLUME_WATCH_MOVES.get() && event.getLevel() instanceof ServerLevel level) {
                guard("volume change", () -> current.volumes.moved(level, pistonPlaces(event), 3));
            }
        }

        /** Les places que ce piston quitte ou gagne : sa tête, ce qu'il pousse ou tire, ce qu'il détruit. */
        private static java.util.List<net.minecraft.core.BlockPos> pistonPlaces(
                net.minecraftforge.event.level.PistonEvent.Pre event) {
            java.util.List<net.minecraft.core.BlockPos> places = new java.util.ArrayList<>();
            places.add(event.getPos());
            places.add(event.getFaceOffsetPos());
            net.minecraft.world.level.block.piston.PistonStructureResolver structure = event.getStructureHelper();
            if (structure != null && structure.resolve()) {
                structure.getToPush().forEach(pos -> {
                    places.add(pos);
                    places.add(pos.relative(structure.getPushDirection()));
                });
                places.addAll(structure.getToDestroy());
            }
            return places;
        }

        /** Une explosion détruit des blocs sans événement de casse : de même, au tick suivant. */
        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
        public void volumeExploded(net.minecraftforge.event.level.ExplosionEvent.Detonate event) {
            if (current != null && SpaceConfig.VOLUME_WATCH_MOVES.get() && event.getLevel() instanceof ServerLevel level) {
                guard("volume change", () -> current.volumes.moved(level, event.getAffectedBlocks(), 1));
            }
        }

        /** Un joueur casse un bloc : la surface où il le casse n'est plus à l'état où le moteur l'a faite. */
        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
        public void broke(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
            if (current != null && event.getPlayer() instanceof net.minecraft.server.level.ServerPlayer
                    && event.getLevel() instanceof ServerLevel level) {
                guard("surface change", () -> current.surfaces.blockChanged(level, event.getPos()));
            }
        }

        /** Un joueur pose un bloc : de même. */
        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
        public void placed(net.minecraftforge.event.level.BlockEvent.EntityPlaceEvent event) {
            if (current != null && event.getEntity() instanceof net.minecraft.server.level.ServerPlayer
                    && event.getLevel() instanceof ServerLevel level) {
                guard("surface change", () -> current.surfaces.blockChanged(level, event.getPos()));
            }
        }

        // Avant les auditeurs de priorité normale : une combinaison d'un mod a le dernier mot sur le souffle.
        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGH)
        public void breathe(LivingBreatheEvent event) {
            if (current != null && !event.getEntity().level().isClientSide) {
                guard("breathing", () -> current.effects.breathe(event));
            }
        }

        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGH)
        public void fall(LivingFallEvent event) {
            if (current != null && !event.getEntity().level().isClientSide) {
                guard("fall", () -> current.effects.fall(event));
            }
        }

        @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
        public void joinedLevel(EntityJoinLevelEvent event) {
            // Le bloc affiché d'une météorite relu du disque (arrêt brutal, chunk déchargé) : elle n'existe plus.
            if (!event.getLevel().isClientSide() && event.loadedFromDisk()
                    && event.getEntity().getTags().contains(MeteorFlight.SHOWN)) {
                event.setCanceled(true);
                return;
            }
            if (current != null && !event.getLevel().isClientSide()) {
                guard("falling entities", () -> current.effects.joined(event.getEntity()));
                guard("cell erasing", () -> current.regions.arrived(event.getEntity()));
            }
        }

        @SubscribeEvent
        public void changedChunk(EntityEvent.EnteringSection event) {
            if (current != null && event.didChunkChange() && !event.getEntity().level().isClientSide()) {
                guard("cell erasing", () -> current.regions.arrived(event.getEntity()));
            }
        }

        @SubscribeEvent
        public void seen(PlayerEvent.StartTracking event) {
            if (current != null && event.getEntity() instanceof ServerPlayer player) {
                guard("environment effects", () -> current.effects.seen(player, event.getTarget()));
            }
        }

        @SubscribeEvent
        public void changedWorld(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (current != null && event.getEntity() instanceof ServerPlayer player) {
                guard("environment effects", () -> current.effects.changedWorld(player));
                guard("world border", () -> current.levels.sendBorder(player));
            }
        }

        @SubscribeEvent
        public void cloned(PlayerEvent.Clone event) {
            if (current != null && event.getOriginal() instanceof ServerPlayer original) {
                guard("environment effects", () -> current.effects.release(original));
            }
        }

        @SubscribeEvent
        public void chunkLoaded(ChunkEvent.Load event) {
            if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk) {
                BlockGuard.follow(level, chunk);
                SECTIONS.loaded(chunk);
            }
        }

        @SubscribeEvent
        public void chunkUnloaded(ChunkEvent.Unload event) {
            if (event.getLevel() instanceof ServerLevel && event.getChunk() instanceof LevelChunk chunk) {
                SECTIONS.unloaded(chunk);
            }
        }

        @SubscribeEvent
        public void tick(TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.START) {
                BlockGuard.reset();
            }
            if (event.phase == TickEvent.Phase.END && current != null) {
                guard("replaced chunk sections", () -> SECTIONS.tick(current));
                current.tick();
            }
        }

        @SubscribeEvent
        public void worldTicked(TickEvent.LevelTickEvent event) {
            if (event.phase == TickEvent.Phase.END && current != null && event.level instanceof ServerLevel level
                    && level.dimension() == Level.OVERWORLD) {
                guard("Overworld clock", () -> current.levels.hold(level));
            }
        }

        @SubscribeEvent
        public void save(LevelEvent.Save event) {
            if (current == null || !(event.getLevel() instanceof Level level)) {
                return;
            }
            if (level.dimension() == Level.OVERWORLD) {
                current.save();
            }
            if (level instanceof ServerLevel serverLevel) {
                guard("world state", () -> current.levels.saved(serverLevel));
            }
            // Les notes des passages et les journaux des constructions finies n'attendaient que cette sauvegarde pour être
            // clos ; ils le sont une fois que le disque a tout reçu.
            if (level instanceof ServerLevel serverLevel) {
                current.disk.saved(serverLevel);
            }
        }

        /** Dormir ne fait pas passer la nuit dans un monde dont le moteur règle l'heure : il la reposerait aussitôt. */
        @SubscribeEvent
        public void slept(SleepFinishedTimeEvent event) {
            if (current != null && !SpaceConfig.SLEEP_SKIPS_CLOCKED_NIGHTS.get()
                    && event.getLevel() instanceof ServerLevel level && current.levels.clocked(level)) {
                event.setTimeAddition(level.getDayTime());
            }
        }

        @SubscribeEvent
        public void stopping(ServerStoppingEvent event) {
            if (current != null) {
                current.procedural.close();
                // Avant la fermeture des mondes : les blocs affichés ne sont pas sauvegardés.
                guard("meteors", current.meteors::stop);
                current.dimensions.shutdown();
                guard("environment effects", current.effects::stop);
                guard("altitude stretch", current.stretches::clear);
                guard("AxionEngine environment", current.axionEnvironments::stop);
                guard("vessel bodies", current.vessels::tickBodies);
                guard("viewpoints", () -> current.server.getPlayerList().getPlayers()
                        .forEach(current.viewpoints::remember));
                current.save();
            }
        }

        @SubscribeEvent
        public void stopped(ServerStoppedEvent event) {
            // Ce qu'un mod a changé en jeu ne passe pas au monde suivant.
            Definitions.flightZones.forgetChanges();
            Definitions.spaces.forgetChanges();
            SettingOverrides.forgetChanges();
            SpaceServer stopped = current;
            current = null;
            ChunkHolds.forget();
            RegionProtection.unsubscribe();
            BlockGuard.arm(false);
            SECTIONS.arm(false);
            AxionBridge.unfollow();
            if (stopped != null) {
                guard("journals of the closed worlds", stopped.disk::stopped);
                stopped.background.shutdown();
                try {
                    stopped.background.awaitTermination(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                guard("closing the storage", stopped.simulation::close);
            }
        }

        @SubscribeEvent
        public void chunkSaved(ChunkDataEvent.Save event) {
            if (current != null && event.getLevel() instanceof ServerLevel level
                    && event.getChunk() instanceof LevelChunk chunk) {
                guard("region mirrors", () -> current.mirrors.capture(level, chunk));
            }
        }

        @SubscribeEvent
        public void left(PlayerEvent.PlayerLoggedOutEvent event) {
            if (current != null) {
                if (event.getEntity() instanceof ServerPlayer player) {
                    guard("viewpoint", () -> current.viewpoints.remember(player));
                }
                current.regions.forget(event.getEntity().getUUID());
                current.visibility.forget(event.getEntity().getUUID());
                current.requests.forget(event.getEntity().getUUID());
                guard("zones", () -> current.zones.left(event.getEntity().getUUID()));
                if (event.getEntity() instanceof ServerPlayer player) {
                    guard("environment effects", () -> current.effects.forget(player));
                }
                // Avant qu'il quitte son siège : il reste de son équipage.
                current.vessels.departing(event.getEntity().getUUID());
            }
        }

        /**
         * Minecraft met dans l'Overworld qui a été sauvegardé dans une dimension disparue (mod ou pack retiré), mais
         * garde ses anciennes coordonnées : en plein ciel ou dans la roche. Si cette dimension est un monde que le moteur a créé
         * puis déchargé (il l'a fait au repos après le départ du joueur), il est d'abord <b>rouvert</b> : Minecraft lit les données
         * du joueur ici, puis cherche son monde, qui est alors là et le joueur revient où il était.
         */
        @SubscribeEvent
        public void loading(PlayerEvent.LoadFromFile event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) {
                return;
            }
            ResourceKey<Level> saved = savedDimension(new File(event.getPlayerDirectory(), event.getPlayerUUID() + ".dat"));
            if (saved == null || player.server.getLevel(saved) != null) {
                return;
            }
            SpaceServer space = current;
            boolean reopened = space != null && player.server.isSameThread()
                    && guarded("world of a player", () -> space.dimensions.reopenNow(saved).isPresent());
            if (!reopened) {
                displaced.add(player.getUUID());
            }
        }

        /** La dimension où ce fichier dit que le joueur était, ou {@code null} s'il n'en dit pas. */
        private static ResourceKey<Level> savedDimension(File file) {
            if (!file.isFile()) {
                return null;
            }
            try {
                ResourceLocation saved = ResourceLocation.tryParse(NbtIo.readCompressed(file).getString("Dimension"));
                return saved == null || saved.getPath().isEmpty() ? null : ResourceKey.create(Registries.DIMENSION, saved);
            } catch (IOException e) {
                EriniumSpace.LOGGER.warn("Cannot read {}", file, e);
                return null;
            }
        }

        private static boolean guarded(String what, java.util.function.BooleanSupplier work) {
            try {
                return work.getAsBoolean();
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Space: {} failed", what, e);
                return false;
            }
        }

        /** Personne ne reste dans le vide d'une dimension disparue, ni dans celle d'un espace coupé ou illisible. */
        @SubscribeEvent
        public void joined(PlayerEvent.PlayerLoggedInEvent event) {
            if (event.getEntity() instanceof ServerPlayer player && (displaced.remove(player.getUUID())
                    || current == null && !player.hasPermissions(2)
                            && RegionProtection.closed(Convert.dimension(player.level())))) {
                Transits.toSpawn(player);
            }
            if (current != null && event.getEntity() instanceof ServerPlayer player) {
                current.vessels.returning(player);
                guard("world border", () -> current.levels.sendBorder(player));
                // Un client neuf ne sait rien : on repart de zéro.
                current.visibility.forget(player.getUUID());
                SpaceNetwork.sendClock(player, current.simulation.clock().time(), current.simulation.clock().rate());
                guard("client view", () -> current.visibility.sync(player));
            }
        }

        /** Mourir ou quitter l'espace détache le joueur : rien ne doit l'y ramener. */
        @SubscribeEvent
        public void respawned(PlayerEvent.PlayerRespawnEvent event) {
            if (current != null) {
                current.regions.forget(event.getEntity().getUUID());
                // Ce qu'une zone lui faisait ne le suit pas : s'il réapparaît dedans, il y entre à nouveau.
                guard("zones", () -> current.zones.left(event.getEntity().getUUID()));
                // Minecraft a pu recopier les attributs de l'ancien corps.
                if (event.getEntity() instanceof ServerPlayer player) {
                    guard("environment effects", () -> current.effects.release(player));
                    guard("world border", () -> current.levels.sendBorder(player));
                    // Rentrer de l'End vivant réapparaît aussi : ce n'est pas un retour de la mort.
                    if (!event.isEndConquered()) {
                        guard("radiation dose", () -> current.effects.returned(player));
                    }
                }
            }
        }

        /** Une entité détruite ou morte n'est plus à bord. */
        @SubscribeEvent
        public void died(LivingDeathEvent event) {
            if (current != null && !event.getEntity().level().isClientSide) {
                guard("crew of the dead", () -> current.vessels.gone(event.getEntity()));
                // Son lit ou son point d'ancrage est peut-être dans un monde que le moteur a déchargé : on le rouvre avant le clic.
                if (event.getEntity() instanceof ServerPlayer player) {
                    guard("world of the respawn", () -> current.dimensions.reopenForRespawn(player));
                }
            }
        }

        @SubscribeEvent
        public void unloaded(LevelEvent.Unload event) {
            if (current != null && event.getLevel() instanceof ServerLevel level) {
                guard("environment effects", () -> current.effects.unloaded(level));
                guard("AxionEngine environment", () -> current.axionEnvironments.unloaded(level));
                guard("meteors", () -> current.meteors.unloaded(level));
                // Les chunks d'un monde fermé ne sont pas tous annoncés un à un : rien ne doit les retenir.
                SECTIONS.closed(level);
            }
        }

        @SubscribeEvent
        public void removed(EntityLeaveLevelEvent event) {
            if (current != null && !event.getLevel().isClientSide()) {
                guard("environment effects", () -> current.effects.left(event.getEntity()));
            }
            Entity.RemovalReason reason = event.getEntity().getRemovalReason();
            if (current != null && !event.getLevel().isClientSide() && reason != null && reason.shouldDestroy()
                    && !(event.getEntity() instanceof ServerPlayer)) {
                guard("crew of removed entities", () -> current.vessels.gone(event.getEntity()));
            }
        }
    }
}
