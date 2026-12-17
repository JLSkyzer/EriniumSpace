package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.core.sites.Site;
import fr.eriniumgroup.space.core.stations.Parcels;
import fr.eriniumgroup.space.core.stations.Station;
import fr.eriniumgroup.space.core.legacy.vessels.Vessel;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Relie l'univers du cœur à la vie du serveur. Une seule instance, présente seulement si le mod est actif. */
public final class SpaceServer {
    private static final int CLOCK_SYNC_TICKS = 20;
    private static final LevelResource DIRECTORY = new LevelResource(EriniumSpace.ID);

    private static volatile SpaceServer current;

    private final MinecraftServer server;
    private final SpaceSimulation simulation;
    private final ExecutorService background = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "eriniumspace-io");
        thread.setDaemon(true);
        return thread;
    });
    /** D'où chaque joueur regarde le ciel spatial. */
    private final Map<UUID, Anchor> viewpoints = new HashMap<>();
    private final Stations stations;
    private final Shuttles shuttles;
    private final Exploration exploration;
    /** La version de la liste des stations que chaque joueur a reçue. */
    private final Map<UUID, Long> stationsSent = new HashMap<>();
    private int ticks;
    private long tickNanos;
    private double averageTickMillis;
    private int definitionsSent = Definitions.version();

    private SpaceServer(MinecraftServer server, SpaceSimulation simulation) {
        this.server = server;
        this.simulation = simulation;
        this.stations = new Stations(server, simulation.stations(), simulation.mirror(), background,
                parcel -> simulation.vessels().atParcel(parcel).isPresent(), this::sitePad);
        this.exploration = new Exploration(server, simulation);
        this.shuttles = new Shuttles(server, simulation, stations, exploration, this::sendViewpoint);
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

    /** {@code null} quand le mod est coupé ou n'a pas pu ouvrir ses données. */
    @Nullable
    public static SpaceServer get() {
        return current;
    }

    public SpaceSimulation simulation() {
        return simulation;
    }

    /** Sans lieu connu, on regarde depuis une orbite basse de la planète de l'Overworld. */
    @Nullable
    public Anchor viewpointOf(ServerPlayer player) {
        if (player.level().dimension() == SpaceDimension.KEY) {
            Anchor shuttle = shuttles.boarded(player)
                    .flatMap(vessel -> shuttles.navigation().anchor(vessel.at())).orElse(null);
            if (shuttle != null) {
                return shuttle;
            }
            Anchor station = simulation.stations()
                    .atParcel(Parcels.indexAt(player.getBlockX(), player.getBlockZ()))
                    .map(Station::anchor).orElse(null);
            if (station != null) {
                return station;
            }
            Anchor site = simulation.sites().atParcel(Parcels.indexAt(player.getBlockX(), player.getBlockZ()))
                    .map(Site::anchor).orElse(null);
            if (site != null) {
                return site;
            }
        }
        Anchor known = viewpoints.get(player.getUUID());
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
        viewpoints.put(player.getUUID(), Anchor.lowOrbit(body, 2.6));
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
                SpaceNetwork.sendStations(player, simulation.stations().visibleTo(player.getUUID()).stream()
                        .limit(128).map(s -> new SpaceNetwork.StationView(s.id(), s.name(), s.anchor(),
                                stations.silhouette(s.id())))
                        .toList());
            }
        }
    }

    private void tick() {
        long start = System.nanoTime();
        guard("storage", () -> simulation.tick(0.05));
        shuttles.tickTransits();
        if (ticks % 10 == 0) {
            guard("bounds", () -> stations.keepInBounds(shuttles::evict));
        }
        if (ticks % 40 == 0) {
            guard("station sync", this::sendStations);
        }
        if (ticks % 100 == 0) {
            guard("silhouettes", stations::refreshStale);
        }
        if (ticks % 20 == 0) {
            guard("voyages", shuttles::tick);
            guard("exploration", exploration::beat);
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
        int interval = SpaceConfig.BACKUP_INTERVAL_MINUTES.get();
        if (interval > 0 && ticks % (interval * 1200) == 0) {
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
        } catch (UncheckedIOException e) {
            EriniumSpace.LOGGER.error("Cannot save the space universe", e);
        }
    }

    public static final class Events {
        @SubscribeEvent
        public void started(ServerStartedEvent event) {
            current = null;
            if (!SpaceConfig.ENABLED.get()) {
                EriniumSpace.LOGGER.info("Erinium Space is disabled by configuration; saved data is left untouched");
                return;
            }
            MinecraftServer server = event.getServer();
            Path directory = server.getWorldPath(DIRECTORY);
            try {
                SpaceSimulation simulation = SpaceSimulation.open(directory, new SpaceSimulation.Settings(
                        SpaceConfig.SECTOR_SIZE.get(), SpaceConfig.EMPTY_SECTOR_GRACE_SECONDS.get(),
                        SpaceConfig.BACKUPS_KEPT.get()), System.currentTimeMillis());
                simulation.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
                current = new SpaceServer(server, simulation);
                current.stations.refreshSilhouettes();
                if (!AxionBridge.ready()) {
                    EriniumSpace.LOGGER.warn("AxionEngine is not running: the space keeps working, vehicles cannot be embodied");
                }
            } catch (IOException | RuntimeException e) {
                // Le monde doit se charger quand même : on coupe l'espace, sans rien effacer.
                EriniumSpace.LOGGER.error("Space features are off: cannot open {}", directory, e);
            }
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
            }
        }

        @SubscribeEvent
        public void chunkSaved(ChunkDataEvent.Save event) {
            if (current != null && event.getLevel() instanceof ServerLevel level
                    && level.dimension() == SpaceDimension.KEY && event.getChunk() instanceof LevelChunk chunk) {
                current.stations.capture(level, chunk);
            }
        }

        @SubscribeEvent
        public void left(PlayerEvent.PlayerLoggedOutEvent event) {
            if (current != null) {
                current.stations.forget(event.getEntity().getUUID());
                current.exploration.forget(event.getEntity().getUUID());
                current.viewpoints.remove(event.getEntity().getUUID());
                current.stationsSent.remove(event.getEntity().getUUID());
                current.shuttles.forgetTransit(event.getEntity().getUUID());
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
        }

        /** Mourir ou quitter l'espace détache le joueur : rien ne doit l'y ramener. */
        @SubscribeEvent
        public void respawned(PlayerEvent.PlayerRespawnEvent event) {
            if (current != null) {
                current.stations.forget(event.getEntity().getUUID());
                current.shuttles.forgetTransit(event.getEntity().getUUID());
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
