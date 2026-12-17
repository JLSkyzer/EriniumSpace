package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.bodies.Anchor;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.BodyType;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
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
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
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
    private int ticks;
    private long tickNanos;
    private double averageTickMillis;
    private int definitionsSent = Definitions.version();

    private SpaceServer(MinecraftServer server, SpaceSimulation simulation) {
        this.server = server;
        this.simulation = simulation;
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
        viewpoints.put(player.getUUID(), Anchor.lowOrbit(body, 0.7));
        BlockPos deck = new BlockPos(0, SpaceDimension.DECK_Y, 0);
        level.getChunkAt(deck);
        SpaceDimension.buildDeck(level, deck, 3);
        player.teleportTo(level, 0.5, SpaceDimension.DECK_Y + 1, 0.5, player.getYRot(), player.getXRot());
        sendViewpoint(player);
        return true;
    }

    private void sendViewpoint(ServerPlayer player) {
        Anchor anchor = viewpointOf(player);
        if (anchor != null) {
            SpaceNetwork.sendViewpoint(player, anchor);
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

    private void tick() {
        long start = System.nanoTime();
        try {
            simulation.tick(0.05);
        } catch (RuntimeException e) {
            // Un défaut de l'espace ne doit pas faire tomber le serveur.
            EriniumSpace.LOGGER.error("Space storage error", e);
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
            if (current != null && event.getEntity() instanceof ServerPlayer player
                    && event.getTo() == SpaceDimension.KEY) {
                current.sendViewpoint(player);
            }
        }
    }
}
