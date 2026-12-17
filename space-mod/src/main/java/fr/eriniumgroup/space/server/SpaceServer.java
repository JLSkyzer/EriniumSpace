package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.clock.ClockPolicy;
import fr.eriniumgroup.space.api.event.BodyRemoveEvent;
import fr.eriniumgroup.space.api.event.UniverseChangedEvent;
import fr.eriniumgroup.space.api.storage.StorageBackendFactory;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.vessels.Destination;
import fr.eriniumgroup.space.core.simulation.LiveUniverse;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.StorageBackend;
import fr.eriniumgroup.space.core.universe.BodyLayers;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.core.sites.Site;
import fr.eriniumgroup.space.core.stations.Parcels;
import fr.eriniumgroup.space.core.stations.Station;
import fr.eriniumgroup.space.core.legacy.vessels.Vessel;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.util.List;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.Temporary;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.event.level.LevelEvent;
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
    private static final int CLOCK_SYNC_TICKS = 20;
    private static final LevelResource DIRECTORY = new LevelResource(EriniumSpace.ID);

    private static volatile SpaceServer current;
    private static volatile boolean dormant;

    private final MinecraftServer server;
    private final SpaceSimulation simulation;
    private final ExecutorService background;
    private final LiveUniverse universe;
    private final ApiImpl api;
    private final OwnershipImpl ownership;
    private final ObjectServiceImpl objects;
    private final Places places;
    private final Transits transits;
    private final VesselServiceImpl vessels;
    private final Atmospheres atmospheres;
    /** D'où chaque joueur regarde le ciel spatial. */
    private final Map<UUID, Anchor> observed = new HashMap<>();
    private final RegionServiceImpl regions;
    private final EventServiceImpl events;
    private final RegionMirrors mirrors;
    private final Viewpoints viewpoints;
    private final Visibility visibility;
    private final ClientRequests requests;
    private final StationBook stationBook;
    private final Stations stations;
    private final Shuttles shuttles;
    private final Exploration exploration;
    /** La version de la liste des stations que chaque joueur a reçue. */
    private final Map<UUID, Long> stationsSent = new HashMap<>();
    private int ticks;
    private long tickNanos;
    private double averageTickMillis;
    private int definitionsSent;

    private SpaceServer(MinecraftServer server, SpaceSimulation simulation, ExecutorService background) {
        this.server = server;
        this.simulation = simulation;
        this.background = background;
        Definitions.Data data = Definitions.data();
        BodyLayers layers = EriniumSpace.registrations().layers();
        layers.data(data.systems(), data.bodies());
        this.universe = new LiveUniverse(EriniumSpace.registrations().motions(),
                EriniumSpace.registrations().loader(), simulation.store(), layers, new UniverseHooks());
        // Une seconde fois pour les versions des composants des data packs.
        universe.data(data.systems(), data.bodies(), data.componentVersions());
        publish(universe.universe());
        this.definitionsSent = Definitions.version();
        this.api = new ApiImpl(this);
        this.ownership = new OwnershipImpl(this);
        this.places = new Places(this);
        this.transits = new Transits(server);
        this.atmospheres = new Atmospheres(this);
        this.vessels = new VesselServiceImpl(this);
        this.objects = new ObjectServiceImpl(this);
        this.regions = new RegionServiceImpl(this);
        // Un compteur de parcelles perdu ne doit pas faire redonner celle d'une région.
        regions.records().stream().filter(PrototypeRegions::prototype)
                .forEach(region -> simulation.parcels().used(PrototypeRegions.parcel(region.boxes().get(0))));
        this.stationBook = new StationBook(this);
        this.stations = new Stations(server, stationBook, simulation.mirror(), background,
                parcel -> shuttleAt(parcel), this::sitePad, this::prototypeParcel,
                this::inOtherRegion);
        this.events = new EventServiceImpl(this, started -> exploration().announce(started));
        this.exploration = new Exploration(server, simulation, new Sites(this), events);
        this.shuttles = new Shuttles(server, simulation, stations, exploration, vessels, places, transits,
                this::sendViewpoint, this::reserveParcel);
        this.mirrors = new RegionMirrors(this, background);
        this.viewpoints = new Viewpoints(this);
        this.visibility = new Visibility(this);
        this.requests = new ClientRequests(this);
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

    /** Les astres que le client du prototype de ce joueur peut connaître. */
    @Temporary(until = "tâche 12", reason = "le ciel du prototype a encore ses propres définitions")
    public Map<Id, String> visibleDefinitions(ServerPlayer player) {
        Visibility.Sight sight = visibility.sight(player);
        Map<Id, String> seen = new LinkedHashMap<>(Definitions.bodyJson());
        seen.keySet().removeIf(body -> !sight.sees(Ref.body(body)));
        return seen;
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

    RegionServiceImpl regions() {
        return regions;
    }

    /** Les lieux visités. */
    public Sites sites() {
        return exploration.sites();
    }

    /** La prochaine parcelle qu'aucune région n'occupe ; réservée quand la transaction est validée. */
    int reserveParcel(Transaction transaction) {
        Id space = Convert.id(SpaceDimension.KEY.location());
        while (true) {
            int parcel = simulation.parcels().reserve(new Transaction());
            Box box = PrototypeRegions.box(parcel);
            if (regions.overlapping(space, List.of(box)).isEmpty() && !regions.awaitingErasure(space, box)) {
                return simulation.parcels().reserve(transaction);
            }
            simulation.parcels().used(parcel);
        }
    }

    int takeParcel() {
        Transaction transaction = new Transaction();
        int parcel = reserveParcel(transaction);
        simulation.store().commit(transaction);
        simulation.parcels().used(parcel);
        return parcel;
    }

    /** Une parcelle donnée au prototype et que la région d'aucun mod ne recouvre. */
    private boolean prototypeParcel(int parcel) {
        return simulation.parcels().taken(parcel) && regions
                .overlapping(Convert.id(SpaceDimension.KEY.location()), List.of(PrototypeRegions.box(parcel)))
                .stream().allMatch(PrototypeRegions::prototype);
    }

    private boolean inOtherRegion(ServerPlayer player) {
        return regions.recordsAt(Convert.dimension(player.level()), player.blockPosition()).stream()
                .anyMatch(region -> !PrototypeRegions.prototype(region));
    }

    private boolean shuttleAt(int parcel) {
        return shuttles != null && shuttles.at(parcel).isPresent();
    }

    EventServiceImpl events() {
        return events;
    }

    ObjectServiceImpl objects() {
        return objects;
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

    /** Termine sans attendre le prochain tour les trajets dont l'heure est passée. */
    public void finishTrips() {
        vessels.tickTrips(true);
    }

    OwnershipImpl ownership() {
        return ownership;
    }

    /** Un opérateur passe toujours. */
    boolean isOperator(ServerPlayer player) {
        return ownership.isOperator(player);
    }

    private BlockPos sitePad(int parcel) {
        return exploration.padAt(parcel);
    }

    public Exploration exploration() {
        return exploration;
    }

    /** Où se trouve ce joueur dans l'univers : sa navette en vol, ou le lieu d'où il regarde. */
    public Optional<SpacePos> positionOf(ServerPlayer player) {
        double time = simulation.clock().time();
        Vessel flying = shuttles.boarded(player).filter(Vessel::travelling).orElse(null);
        if (flying != null) {
            return Optional.of(flying.voyage().position(time));
        }
        Anchor anchor = viewpointOf(player);
        return anchor == null || Definitions.universe().body(anchor.body()).isEmpty() ? Optional.empty()
                : Optional.of(anchor.position(Definitions.universe(), time));
    }

    public Shuttles shuttles() {
        return shuttles;
    }

    public Stations stations() {
        return stations;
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
        universe.data(data.systems(), data.bodies(), data.componentVersions());
        // Les fichiers écartés ou les composants gardés ont pu changer même si l'univers est le même.
        publish(universe.universe());
    }

    void setTimeRate(double rate) {
        simulation.setTimeRate(rate, System.currentTimeMillis());
        SpaceNetwork.broadcastClock(simulation.clock().time(), simulation.clock().rate());
    }

    private void publish(fr.eriniumgroup.space.core.bodies.Universe snapshot) {
        Definitions.publish(snapshot, universe.problems(), universe::keptVersions);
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
            // Un auditeur qui lève ne doit ni défaire le changement ni arrêter le serveur.
            guard("universe listeners", () -> MinecraftForge.EVENT_BUS.post(new UniverseChangedEvent(snapshot,
                    changes.added(), changes.removed(), changes.changed())));
        }

        @Override
        public void restored(fr.eriniumgroup.space.core.bodies.Universe snapshot) {
            publish(snapshot);
        }

        @Override
        public void problem(String text) {
            EriniumSpace.LOGGER.error("Space universe: {}", text);
        }

        @Override
        public double time() {
            return simulation.clock().time();
        }
    }

    public SpaceSimulation simulation() {
        return simulation;
    }

    /** Sans lieu connu, on regarde depuis une orbite basse de la planète de l'Overworld. */
    @Nullable
    public Anchor viewpointOf(ServerPlayer player) {
        if (player.level().dimension() == SpaceDimension.KEY) {
            Anchor shuttle = shuttles.boarded(player)
                    .filter(vessel -> vessel.at() != null)
                    .flatMap(vessel -> shuttles.navigation().anchor(vessel.at())).orElse(null);
            if (shuttle != null) {
                return shuttle;
            }
            Anchor station = stationBook
                    .atParcel(Parcels.indexAt(player.getBlockX(), player.getBlockZ()))
                    .map(Station::anchor).orElse(null);
            if (station != null) {
                return station;
            }
            Anchor site = sites().atParcel(Parcels.indexAt(player.getBlockX(), player.getBlockZ()))
                    .map(Site::anchor).orElse(null);
            if (site != null) {
                return site;
            }
        }
        Anchor known = observed.get(player.getUUID());
        if (known != null) {
            return known;
        }
        Body home = Definitions.universe().bodyByDimension(Definitions.OVERWORLD)
                .or(() -> Definitions.universe().bodies().stream().filter(b -> b.type() != BodyType.STAR).findFirst())
                .orElse(null);
        return home == null ? null : Anchor.lowOrbit(home, 0.7);
    }

    /** Emmène le joueur sur le pont d'observation, en orbite autour de {@code body}. */
    public boolean observe(ServerPlayer player, Body body) {
        ServerLevel level = server.getLevel(SpaceDimension.KEY);
        if (level == null) {
            return false;
        }
        // À cette phase on arrive plutôt du côté éclairé de l'astre.
        observed.put(player.getUUID(), Anchor.lowOrbit(body, 2.6));
        stations.buildDock(level, 0);
        stations.arrive(player, level, 0);
        sendViewpoint(player);
        return true;
    }

    void sendViewpoint(ServerPlayer player) {
        Vessel flying = shuttles.boarded(player).filter(Vessel::travelling).orElse(null);
        if (flying != null) {
            SpaceNetwork.sendViewpoint(player, flying.voyage());
            return;
        }
        Anchor anchor = viewpointOf(player);
        if (anchor != null) {
            SpaceNetwork.sendViewpoint(player, anchor);
        }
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

    private void sendStations() {
        long revision = stations.revision();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!Long.valueOf(revision).equals(stationsSent.put(player.getUUID(), revision))) {
                SpaceNetwork.sendStations(player, stationBook.visibleTo(player.getUUID()).stream()
                        .limit(128).map(s -> new SpaceNetwork.StationView(s.id(), s.name(), s.anchor(),
                                stations.silhouette(s.id())))
                        .toList());
            }
        }
    }

    private void tick() {
        long start = System.nanoTime();
        guard("storage", () -> simulation.tick(0.05));
        transits.tick();
        if (ticks % 5 == 0) {
            guard("trips", () -> vessels.tickTrips(ticks % 100 == 0));
        }
        if (ticks % 10 == 0) {
            guard("vessel bodies", vessels::tickBodies);
            guard("atmospheres", atmospheres::tick);
            guard("objects", objects::tick);
            guard("regions", regions::tick);
        }
        if (ticks % 10 == 0) {
            guard("bounds", () -> stations.keepInBounds(shuttles::evict));
        }
        if (ticks % 5 == 0) {
            guard("region confinement", regions::recall);
        }
        guard("cell erasing", regions::erase);
        if (ticks % 40 == 0) {
            guard("station sync", this::sendStations);
        }
        if (ticks % 100 == 0) {
            guard("silhouettes", stations::refreshStale);
            guard("region miniatures", mirrors::refresh);
        }
        if (ticks % 20 == 0) {
            guard("space events", events::tick);
            guard("voyages", shuttles::tick);
            guard("exploration", exploration::beat);
            requests.tick();
        }
        if (ticks % SpaceConfig.SYNC_INTERVAL_TICKS.get() == 0) {
            guard("client views", visibility::tick);
        }
        tickNanos += System.nanoTime() - start;
        ticks++;
        if (ticks % 20 == 0) {
            averageTickMillis = tickNanos / 20 / 1e6;
            tickNanos = 0;
        }
        if (definitionsSent != Definitions.version()) {
            definitionsSent = Definitions.version();
            server.getPlayerList().getPlayers().forEach(player -> SpaceNetwork.sendDefinitions(player, this));
        }
        if (ticks % CLOCK_SYNC_TICKS == 0) {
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
        try {
            simulation.save(System.currentTimeMillis());
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Cannot save the space universe", e);
        }
    }

    public static final class Events {
        /** Le support ouvert avant que le monde ne soit chargé. */
        private StorageBackend backend;

        @SubscribeEvent
        public void aboutToStart(ServerAboutToStartEvent event) {
            current = null;
            backend = null;
            dormant = false;
            if (!SpaceConfig.ENABLED.get()) {
                EriniumSpace.LOGGER.info("Erinium Space is disabled by configuration; saved data is left untouched");
                return;
            }
            if (!Definitions.declaredByData() && !EriniumSpace.registrations().any()) {
                dormant = true;
                EriniumSpace.LOGGER.info("Erinium Space sleeps: no mod or data pack declares anything for it");
                return;
            }
            backend = openBackend(event.getServer(), event.getServer().getWorldPath(DIRECTORY));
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
                    return RecordBackend.open(directory.resolve("data"));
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
                simulation.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
                current = new SpaceServer(server, simulation, background);
                current.stations.refreshSilhouettes();
                if (!AxionBridge.ready()) {
                    EriniumSpace.LOGGER.warn("AxionEngine is not running: the space keeps working, vehicles cannot be embodied");
                }
            } catch (IOException | RuntimeException e) {
                // Le monde doit se charger quand même : on coupe l'espace, sans rien effacer.
                current = null;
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

        @SubscribeEvent
        public void tick(TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.END && current != null) {
                current.tick();
            }
        }

        @SubscribeEvent
        public void save(LevelEvent.Save event) {
            if (current != null && event.getLevel() instanceof Level level && level.dimension() == Level.OVERWORLD) {
                current.save();
            }
        }

        @SubscribeEvent
        public void stopping(ServerStoppingEvent event) {
            if (current != null) {
                guard("vessel bodies", current.vessels::tickBodies);
                guard("viewpoints", () -> current.server.getPlayerList().getPlayers()
                        .forEach(current.viewpoints::remember));
                current.save();
            }
        }

        @SubscribeEvent
        public void stopped(ServerStoppedEvent event) {
            SpaceServer stopped = current;
            current = null;
            if (stopped != null) {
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
                if (level.dimension() == SpaceDimension.KEY) {
                    current.stations.capture(level, chunk);
                }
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
                current.stations.forget(event.getEntity().getUUID());
                current.exploration.forget(event.getEntity().getUUID());
                current.observed.remove(event.getEntity().getUUID());
                current.visibility.forget(event.getEntity().getUUID());
                current.stationsSent.remove(event.getEntity().getUUID());
            }
        }

        /** Espace coupé ou illisible : personne n'y reste coincé. */
        @SubscribeEvent
        public void joined(PlayerEvent.PlayerLoggedInEvent event) {
            if (current == null && event.getEntity() instanceof ServerPlayer player && !player.hasPermissions(2)
                    && player.level().dimension() == SpaceDimension.KEY) {
                ServerLevel overworld = player.server.overworld();
                BlockPos spawn = overworld.getSharedSpawnPos();
                overworld.getChunkAt(spawn);
                BlockPos top = overworld.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn);
                player.teleportTo(overworld, top.getX() + 0.5, top.getY(), top.getZ() + 0.5, 0, 0);
            }
            if (current != null && event.getEntity() instanceof ServerPlayer player) {
                // Un client neuf ne sait rien : on repart de zéro.
                current.visibility.forget(player.getUUID());
                guard("client view", () -> current.visibility.sync(player));
            }
        }

        /** Mourir ou quitter l'espace détache le joueur : rien ne doit l'y ramener. */
        @SubscribeEvent
        public void respawned(PlayerEvent.PlayerRespawnEvent event) {
            if (current != null) {
                current.regions.forget(event.getEntity().getUUID());
                current.stations.forget(event.getEntity().getUUID());
            }
        }

        /** Une entité détruite ou morte n'est plus à bord. */
        @SubscribeEvent
        public void died(LivingDeathEvent event) {
            if (current != null && !event.getEntity().level().isClientSide) {
                guard("crew of the dead", () -> current.vessels.gone(event.getEntity()));
            }
        }

        @SubscribeEvent
        public void removed(EntityLeaveLevelEvent event) {
            Entity.RemovalReason reason = event.getEntity().getRemovalReason();
            if (current != null && !event.getLevel().isClientSide() && reason != null && reason.shouldDestroy()
                    && !(event.getEntity() instanceof ServerPlayer)) {
                guard("crew of removed entities", () -> current.vessels.gone(event.getEntity()));
            }
        }

        @SubscribeEvent
        public void datapackSync(OnDatapackSyncEvent event) {
            if (event.getPlayer() != null) {
                SpaceNetwork.sendDefinitions(event.getPlayer(), current);
                if (current != null) {
                    current.sendViewpoint(event.getPlayer());
                }
            }
        }

        @SubscribeEvent
        public void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (current != null && event.getEntity() instanceof ServerPlayer player) {
                if (event.getTo() == SpaceDimension.KEY) {
                    current.sendViewpoint(player);
                } else if (event.getFrom() == SpaceDimension.KEY) {
                    current.stations.forget(player.getUUID());
                }
            }
        }
    }
}
