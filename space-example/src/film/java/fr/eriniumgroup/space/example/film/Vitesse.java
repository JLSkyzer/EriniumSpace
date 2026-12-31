package fr.eriniumgroup.space.example.film;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.physics.DimensionTerrain;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * La mesure du vol dans le vide ({@code vitesse-mesure}, sans images) : le skiff, son contrôleur coupé par le montage
 * ({@code build.gradle}) pour que son régulateur se taise, est lancé à 350, 500, 1000 puis 2000 m/s, un vrai client à
 * bord. Chaque palier écrit au journal des lignes
 * {@code [vitesse]} : vitesse tenue, retenues, chunks, attente des entités, durée de tick, sauts vus par le client.
 * {@code vitesse-vide-mesure} déclare en plus à AxionEngine que la dimension de vol n'a pas de terrain.
 *
 * <p>Les autres ne jouent que 1000 et 2000 m/s et écrivent les deux premiers arrêts d'un palier tick par tick, dix ticks
 * avant et dix après : {@code vitesse-avance-mesure} avec les réglages du moteur, {@code vitesse-arret-mesure} en ne
 * demandant d'avance que les chunks que la garde d'AxionEngine regarde déjà,
 * {@code vitesse-bail-mesure} de même avec le chargement de trajectoire demandé à AxionEngine et renouvelé.
 */
public final class Vitesse {
    private static final double[] SPEEDS = {350, 500, 1000, 2000};
    private static final double[] FAST = {1000, 2000};
    private static final int LEASE = 100;
    private static final int AROUND = 10;
    private static final double SECONDS = 30;
    private static final String CAUSE = "eriniumspace_example:measure";

    private static final Vitesse MEASURE = new Vitesse();

    private static volatile UUID vessel;
    private static volatile boolean seated;
    private static volatile boolean running;
    private static volatile double target;
    private static volatile boolean clientRecording;
    private static volatile boolean leased;

    // Serveur, pendant un palier.
    private final List<Double> held = new ArrayList<>();
    private final List<Double> tickMillis = new ArrayList<>();
    private final List<Double> entityMillis = new ArrayList<>();
    private final List<Integer> entityTicks = new ArrayList<>();
    private final List<Integer> holds = new ArrayList<>();
    private final Map<Long, long[]> waiting = new HashMap<>();
    private final Map<String, Long> before = new HashMap<>();
    private Vec3d lastPlace;
    private Vec3 lastBlock;
    private int ticks;
    private int chunks;
    private int recentres;
    private int slowed;
    private int stillRun;
    private int lost;
    private long started;
    private long tickStart;

    /** Un tick, après la physique : la place en blocs, la vitesse lue, ce que le monde dit du chunk et de celui devant. */
    private record Tick(double millis, Vec3 at, Vec3 velocity, boolean followed, String here, String ahead, long held,
            long stopped) {
    }

    private final List<Tick> trace = new ArrayList<>();
    private long lastEnd;
    /** Les mètres d'un bloc pour l'engin, au dernier tick. */
    private double factor = 1;

    // Client, pendant un palier : la marche du joueur à bord, tick par tick.
    private final List<Vec3> seen = new ArrayList<>();

    private Vitesse() {
    }

    static List<Shot> shots(String name) {
        boolean voidTerrain = name.startsWith("vitesse-vide");
        boolean fast = !name.equals("vitesse-mesure") && !voidTerrain;
        boolean late = fast && !name.startsWith("vitesse-avance");
        leased = name.startsWith("vitesse-bail");
        List<Object> shots = new ArrayList<>(List.of(
                Environnement.hidden("gamerule sendCommandFeedback false", 0.3),
                Environnement.hidden("gamerule doMobSpawning false", 0.3),
                Environnement.hidden("gamemode spectator", 0.5),
                Environnement.onServer((server, player) -> {
                    if (late) {
                        SpaceApi.require(server).settings().set("flight.preloadSeconds", 0.001);
                    }
                    start(server, player, voidTerrain);
                }, 8),
                Environnement.onServer(Vitesse::sit, 4),
                Environnement.await(() -> seated, 10),
                Environnement.view(CameraType.THIRD_PERSON_BACK)));
        for (double speed : fast ? FAST : SPEEDS) {
            shots.add(Environnement.onServer((server, player) -> launch(server, speed), 3));
            shots.add(Environnement.onServer((server, player) -> MEASURE.begin(server), 0));
            shots.add(Environnement.film(0, SECONDS, null, "Mesure à " + (int) speed + " m/s"));
            shots.add(Environnement.onServer((server, player) -> MEASURE.end(server), 1));
        }
        return Scenarios.flat(shots.toArray());
    }

    private static void start(MinecraftServer server, ServerPlayer player, boolean voidTerrain) {
        SpaceService space = SpaceApi.require(server);
        UUID id = space.vessels().request(Ids.SKIFF).owner(Owner.player(player.getUUID()))
                .at(Destination.orbit(Ids.id("home"))).create().id();
        space.vessels().fly(id, Ref.body(Ids.id("home")), new Vec3d(0, 56_000, 0));
        // Ni pesanteur d'astre ni frein : la vitesse mesurée est celle que le moteur et AxionEngine laissent.
        var data = space.vessels().get(id).orElseThrow().data().copy();
        data.putDouble(FilmRules.RADIAL, 0);
        space.vessels().setData(id, data);
        VesselState.Flying state = (VesselState.Flying) space.vessels().get(id).orElseThrow().state();
        ServerLevel flight = server.getLevel(Ids.level(state.at().dimension()));
        Vec3d at = state.at().position();
        player.teleportTo(flight, at.x(), at.y() + 3, at.z(), 180, 10);
        vessel = id;
        AxionApi.get().physics().setDimensionSpeedCap(flight.dimension(), OptionalDouble.of(3000));
        if (voidTerrain) {
            AxionApi.get().physics().setDimensionTerrain(flight.dimension(), Optional.of(DimensionTerrain.Terrain.NONE));
        }
        MinecraftForge.EVENT_BUS.register(MEASURE);
        EriniumSpaceExample.LOGGER.info("[vitesse] flight world {}, terrain {}, view distance {}, simulation distance {},"
                        + " java {}, {} processors, max heap {} MB", flight.dimension().location(),
                AxionApi.get().physics().dimensionTerrain(flight).terrain(), server.getPlayerList().getViewDistance(),
                server.getPlayerList().getSimulationDistance(), System.getProperty("java.version"),
                Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() >> 20);
    }

    private static void sit(MinecraftServer server, ServerPlayer player) {
        SpaceService space = SpaceApi.require(server);
        player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        seated = body(space).map(body -> body.sit("pilot", player)).orElse(false);
        EriniumSpaceExample.LOGGER.info("[vitesse] seated: {}", seated);
    }

    private static Optional<PilotableBody> body(SpaceService space) {
        return space.vessels().bodyOf(vessel).filter(PilotableBody.class::isInstance).map(PilotableBody.class::cast);
    }

    private static Optional<Assembly> assembly(SpaceService space) {
        return body(space).flatMap(PilotableBody::key).flatMap(key -> AxionApi.get().assemblies().byId(key));
    }

    private static void launch(MinecraftServer server, double speed) {
        SpaceService space = SpaceApi.require(server);
        Assembly craft = assembly(space).orElseThrow(() -> new IllegalStateException("no craft"));
        craft.forceMaxSpeed(CAUSE, 3000);
        target = speed;
        // Assis, on regarde vers -z : c'est par là qu'il part.
        body(space).orElseThrow().setMotion(new Vec3d(0, 0, -speed), Vec3d.ZERO);
    }

    private static Vec3d place(SpaceService space) {
        return space.poseOf(Ref.vessel(vessel)).orElseThrow().position()
                .relativeTo(space.poseOf(Ref.body(Ids.id("home"))).orElseThrow().position());
    }

    private static final String[] METRICS = {"axion.world.trajectory.follow_hold_ticks",
            "axion.world.trajectory.unready_stops", "axion.world.trajectory.chunks_requested",
            "axion.world.trajectory.chunks_arrived", "axion.world.trajectory.chunks_deferred",
            "axion.world.trajectory.latency_ticks_total", "axion.prediction.corrections"};

    private static OptionalDouble metric(String name) {
        return AxionApi.get().diagnostics().metric(name).map(reading -> OptionalDouble.of(reading.value()))
                .orElse(OptionalDouble.empty());
    }

    private void begin(MinecraftServer server) {
        held.clear();
        tickMillis.clear();
        entityMillis.clear();
        entityTicks.clear();
        holds.clear();
        waiting.clear();
        before.clear();
        for (String name : METRICS) {
            metric(name).ifPresent(value -> before.put(name, (long) value));
        }
        lastPlace = null;
        lastBlock = null;
        ticks = 0;
        chunks = 0;
        recentres = 0;
        slowed = 0;
        stillRun = 0;
        lost = 0;
        tickStart = 0;
        trace.clear();
        lastEnd = 0;
        synchronized (seen) {
            seen.clear();
        }
        started = System.nanoTime();
        running = true;
        clientRecording = true;
    }

    private void end(MinecraftServer server) {
        running = false;
        clientRecording = false;
        if (stillRun > 0) {
            holds.add(stillRun);
        }
        double seconds = (System.nanoTime() - started) / 1e9;
        String speed = String.format(Locale.ROOT, "%.0f", target);
        log("%s m/s: %d server ticks in %.1f s; speed held median %.1f, minimum %.1f m/s (distance travelled a tick);"
                        + " %d ticks under 95 %% of the target, %d without the craft", speed, ticks, seconds,
                percentile(held, 50), percentile(held, 0), slowed, lost);
        log("%s m/s: %d holds (no movement), longest %d ticks, %d ticks held in all; %d recentres", speed, holds.size(),
                holds.stream().mapToInt(Integer::intValue).max().orElse(0),
                holds.stream().mapToInt(Integer::intValue).sum(), recentres);
        log("%s m/s: %d chunks became full (%.1f a second), %d of them got their entities: delay p50 %.1f ms, p95 %.1f ms,"
                        + " max %.1f ms (p50 %.0f ticks, max %.0f ticks); %d still waiting", speed, chunks,
                chunks / seconds, entityMillis.size(), percentile(entityMillis, 50), percentile(entityMillis, 95),
                percentile(entityMillis, 100), percentile(entityTicks, 50), percentile(entityTicks, 100),
                waiting.size());
        log("%s m/s: server tick p50 %.1f ms, p95 %.1f ms, p99 %.1f ms, max %.1f ms", speed,
                percentile(tickMillis, 50), percentile(tickMillis, 95), percentile(tickMillis, 99),
                percentile(tickMillis, 100));
        StringBuilder said = new StringBuilder();
        for (String name : METRICS) {
            OptionalDouble now = metric(name);
            said.append(' ').append(name.substring("axion.".length())).append('=').append(now.isPresent()
                    ? String.valueOf((long) now.getAsDouble() - before.getOrDefault(name, 0L)) : "absent");
        }
        log("%s m/s: AxionEngine counters over the window:%s", speed, said);
        client(speed);
        stops(speed);
    }

    /** Les deux premiers arrêts, tick par tick ; le milieu d'un long arrêt est résumé. */
    private void stops(String speed) {
        int shown = 0;
        for (int i = 1; i < trace.size() && shown < 2; i++) {
            if (!still(i) || i > 1 && still(i - 1)) {
                continue;
            }
            shown++;
            int end = i;
            while (end < trace.size() && still(end)) {
                end++;
            }
            log("%s m/s: stop at tick %d, %d ticks long, %.1f metres a block", speed, i, end - i, factor);
            for (int j = Math.max(1, i - AROUND); j < Math.min(trace.size(), end + AROUND); j++) {
                if (j == i + 4 && end - i > 9) {
                    log("  ... %d ticks", end - i - 8);
                    j = end - 4;
                }
                Tick tick = trace.get(j);
                log("  t%+4d %5.1f ms x %.3f z %.3f moved %.4f | v (%.3f, %.3f, %.3f) | %s here %s ahead %s | hold %d"
                                + " stop %d", j - i, tick.millis(), tick.at().x, tick.at().z,
                        tick.at().distanceTo(trace.get(j - 1).at()), tick.velocity().x, tick.velocity().y,
                        tick.velocity().z, tick.followed() ? "followed" : "HIDDEN", tick.here(), tick.ahead(),
                        tick.held(), tick.stopped());
            }
        }
    }

    private boolean still(int i) {
        return trace.get(i).at().distanceTo(trace.get(i - 1).at()) < 0.05 * target * 0.05 / factor;
    }

    private static String chunk(ServerLevel level, Vec3 at) {
        BlockPos place = BlockPos.containing(at);
        return (level.getChunkSource().getChunkNow(place.getX() >> 4, place.getZ() >> 4) != null ? "F" : "-")
                + (level.areEntitiesLoaded(ChunkPos.asLong(place)) ? "E" : "-")
                + (level.isPositionEntityTicking(place) ? "T" : "-");
    }

    /** Les pas du joueur vus par le client : la distance d'un tick à l'autre, et ce qui en sort. */
    private void client(String speed) {
        List<Double> steps = new ArrayList<>();
        int backwards = 0;
        int recentred = 0;
        synchronized (seen) {
            for (int i = 1; i < seen.size(); i++) {
                Vec3 step = seen.get(i).subtract(seen.get(i - 1));
                // Le moteur recentre tout ce qui s'éloigne : ce saut-là est voulu, et compté à part.
                if (step.length() > 500) {
                    recentred++;
                    continue;
                }
                steps.add(step.length());
                // Il vole vers -z : un pas vers +z est un retour en arrière.
                if (step.z > 0.05) {
                    backwards++;
                }
            }
        }
        double median = percentile(steps, 50);
        long jumps = steps.stream().filter(step -> step > 2 * median + 1).count();
        long stops = steps.stream().filter(step -> step < 0.1 * median).count();
        log("%s m/s: client saw %d ticks, step p50 %.2f blocks, mean %.2f, p99 %.2f, max %.2f; %d steps over twice the"
                        + " median plus a block, %d under a tenth of it, %d backwards, %d recentres left out", speed,
                steps.size(), median, steps.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN),
                percentile(steps, 99), percentile(steps, 100), jumps, stops, backwards, recentred);
    }

    private static void log(String format, Object... values) {
        EriniumSpaceExample.LOGGER.info("[vitesse] " + String.format(Locale.ROOT, format, values));
    }

    private static double percentile(List<? extends Number> values, double percent) {
        if (values.isEmpty()) {
            return Double.NaN;
        }
        List<Double> sorted = values.stream().map(Number::doubleValue).sorted().collect(Collectors.toList());
        return sorted.get((int) Math.round(percent / 100 * (sorted.size() - 1)));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void server(TickEvent.ServerTickEvent event) {
        if (!running) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (event.phase == TickEvent.Phase.START) {
            tickStart = System.nanoTime();
            if (leased && server.getTickCount() % (LEASE / 2) == 0) {
                assembly(SpaceApi.require(server)).ifPresent(craft -> {
                    if (!craft.requestTrajectoryLoading(LEASE)) {
                        log("lease refused");
                    }
                });
            }
            return;
        }
        // La durée d'un tick, du début à la fin, physique d'AxionEngine comprise : elle tourne à la fin du tick, et cet
        // abonné, inscrit après elle au même rang, passe après.
        if (tickStart != 0) {
            tickMillis.add((System.nanoTime() - tickStart) / 1e6);
        }
        ticks++;
        SpaceService space = SpaceApi.require(server);
        Optional<PilotableBody> craft = body(space);
        if (craft.isEmpty()) {
            lost++;
            return;
        }
        Vec3d place = place(space);
        Vec3d at = craft.get().location().position();
        Vec3 block = new Vec3(at.x(), at.y(), at.z());
        if (lastPlace != null) {
            double speed = place.minus(lastPlace).length() / 0.05;
            held.add(speed);
            if (speed < 0.95 * target) {
                slowed++;
            }
            if (speed < 0.05 * target) {
                stillRun++;
            } else if (stillRun > 0) {
                holds.add(stillRun);
                stillRun = 0;
            }
            if (block.distanceTo(lastBlock) > 3 * target * 0.05 / craft.get().distanceFactor() + 8) {
                recentres++;
            }
        }
        lastPlace = place;
        lastBlock = block;
        factor = craft.get().distanceFactor();
        ServerLevel flight = server.getLevel(Ids.level(craft.get().location().dimension()));
        assembly(space).ifPresent(one -> {
            long now = System.nanoTime();
            Vec3 velocity = one.linearVelocity();
            trace.add(new Tick(lastEnd == 0 ? 0 : (now - lastEnd) / 1e6, block, velocity,
                    flight.getEntity(one.entity().getId()) == one.entity(), chunk(flight, block),
                    chunk(flight, block.add(velocity.scale(0.1))),
                    (long) metric(METRICS[0]).orElse(-1), (long) metric(METRICS[1]).orElse(-1)));
            lastEnd = now;
        });
        for (var one = waiting.entrySet().iterator(); one.hasNext();) {
            var entry = one.next();
            if (flight.areEntitiesLoaded(entry.getKey())) {
                entityMillis.add((System.nanoTime() - entry.getValue()[0]) / 1e6);
                entityTicks.add((int) (ticks - entry.getValue()[1]));
                one.remove();
            }
        }
    }

    @SubscribeEvent
    public void chunk(ChunkEvent.Load event) {
        if (running && event.getLevel() instanceof ServerLevel level
                && level.dimension().location().getPath().equals("flight")) {
            chunks++;
            ChunkPos at = event.getChunk().getPos();
            waiting.put(at.toLong(), new long[] {System.nanoTime(), ticks});
        }
    }

    @SubscribeEvent
    public void client(TickEvent.ClientTickEvent event) {
        if (clientRecording && event.phase == TickEvent.Phase.END && Minecraft.getInstance().player != null) {
            synchronized (seen) {
                seen.add(Minecraft.getInstance().player.position());
            }
        }
    }
}
