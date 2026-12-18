package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.EnergyStore;
import dev.axion.api.assembly.SeatResult;
import dev.axion.api.assembly.Transform;
import dev.axion.api.content.DefinitionRef;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.DistanceScale;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Ce que le pont attend d'AxionEngine, essayé avant d'en dépendre : une sonde par hypothèse, sur les engins d'exemple
 * d'AxionEngine. Elles restent comme essais de non-régression à chaque changement d'épingle.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AxionProbeGameTests {
    private static final ResourceKey<Level> FLIGHT = ResourceKey.create(Registries.DIMENSION,
            new ResourceLocation(EriniumSpace.ID, "test_flight"));
    private static final DefinitionRef BUGGY = new DefinitionRef(new ResourceLocation("axion", "example/buggy"));
    private static final String SEAT = "conducteur";

    /** Vitesse imposée : 10 m/s pendant 40 ticks font 20 blocs. */
    @GameTest(template = "empty", batch = "axionSpeed", timeoutTicks = 600)
    public static void probeSpawnAndSpeed(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Probe probe = new Probe(helper, flight(helper), new Vec3(1000.5, 150, 0.5), 3);
        double[] start = new double[1];
        helper.startSequence()
                .thenWaitUntil(probe::loaded)
                .thenExecute(probe::spawn)
                .thenWaitUntil(probe::ready)
                .thenExecute(() -> {
                    probe.seat();
                    start[0] = probe.craft.transform().position().x;
                })
                .thenExecuteFor(40, () -> probe.craft.setLinearVelocity(new Vec3(10, 0, 0)))
                .thenExecute(() -> {
                    double moved = probe.craft.transform().position().x - start[0];
                    EriniumSpace.LOGGER.info("probe speed: moved {} blocks in 40 ticks at 10 m/s", moved);
                    helper.assertTrue(Math.abs(moved - 20) <= 3, "moved " + moved + " blocks");
                    probe.close();
                })
                .thenSucceed();
    }

    /** Un engin monte au-dessus de la hauteur de construction sans s'arrêter. */
    @GameTest(template = "empty", batch = "axionHeight", timeoutTicks = 800)
    public static void probeAboveBuildHeight(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        ServerLevel level = flight(helper);
        Probe probe = new Probe(helper, level, new Vec3(2000.5, 300, 0.5), 1);
        helper.startSequence()
                .thenWaitUntil(probe::loaded)
                .thenExecute(probe::spawn)
                .thenWaitUntil(probe::ready)
                .thenExecute(probe::seat)
                .thenWaitUntil(() -> {
                    probe.craft.setLinearVelocity(new Vec3(0, 20, 0));
                    double y = probe.craft.transform().position().y;
                    helper.assertTrue(y > 400, "height " + y);
                })
                .thenExecute(() -> {
                    EriniumSpace.LOGGER.info("probe height: reached y={} in a world built up to {}",
                            probe.craft.transform().position().y, level.getMaxBuildHeight());
                    probe.close();
                })
                .thenSucceed();
    }

    /** Sans gravité ni air, un engin laissé à lui-même ne bouge pas. */
    @GameTest(template = "empty", batch = "axionWeightless", timeoutTicks = 800)
    public static void probeZeroGravity(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        physics.setEnvironment(FLIGHT, new DimensionEnvironment(DimensionEnvironment.Vector.ZERO,
                DimensionEnvironment.Vector.ZERO, new DimensionEnvironment.Air(0, 63, 8500, 288.15)));
        Probe probe = new Probe(helper, flight(helper), new Vec3(3000.5, 150, 0.5), 1);
        Vec3[] start = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(probe::loaded)
                .thenExecute(probe::spawn)
                .thenWaitUntil(probe::ready)
                .thenExecute(() -> {
                    probe.seat();
                    start[0] = probe.craft.transform().position();
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    double moved = probe.craft.transform().position().distanceTo(start[0]);
                    EriniumSpace.LOGGER.info("probe weightless: moved {} blocks in 100 ticks", moved);
                    physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
                    probe.close();
                    helper.assertTrue(moved < 0.1, "moved " + moved + " blocks");
                })
                .thenSucceed();
    }

    /** Échelle 20 : seul, un engin parcourt un bloc pour vingt mètres ; à deux, proches, aucun. */
    @GameTest(template = "empty", batch = "axionScale", timeoutTicks = 1200)
    public static void probeDistanceScale(GameTestHelper helper) {
        twoCraftUnderScale(helper, 20000, 200);
    }

    /** La même chose à 500 blocs, au-delà d'une grappe de simulation : 1 pour les deux aussi. */
    @GameTest(template = "empty", batch = "axionScaleFar", timeoutTicks = 1200)
    public static void probeDistanceScaleBeyondACluster(GameTestHelper helper) {
        twoCraftUnderScale(helper, 30000, 500);
    }

    private static void twoCraftUnderScale(GameTestHelper helper, int x, int gap) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        physics.setDistanceScale(FLIGHT, new DistanceScale(20, DistanceScale.Axes.ALL, 2000, 4000));
        ServerLevel level = flight(helper);
        Probe alone = new Probe(helper, level, new Vec3(x + 0.5, 150, 0.5), 4);
        Probe other = new Probe(helper, level, new Vec3(x + 0.5, 150, gap + 0.5), 4);
        double[] start = new double[1];
        helper.startSequence()
                .thenWaitUntil(alone::loaded)
                .thenExecute(alone::spawn)
                .thenWaitUntil(alone::ready)
                .thenExecute(alone::seat)
                .thenIdle(40)
                .thenExecute(() -> {
                    double scale = alone.craft.distanceScale();
                    EriniumSpace.LOGGER.info("probe scale: alone, distanceScale={}", scale);
                    helper.assertTrue(Math.abs(scale - 20) <= 0.5, "alone, scale " + scale);
                    start[0] = alone.craft.transform().position().x;
                })
                .thenExecuteFor(40, () -> alone.craft.setLinearVelocity(new Vec3(200, 0, 0)))
                .thenExecute(() -> {
                    double moved = alone.craft.transform().position().x - start[0];
                    EriniumSpace.LOGGER.info("probe scale: 200 m/s for 40 ticks moved {} blocks", moved);
                    helper.assertTrue(Math.abs(moved - 20) <= 2, "moved " + moved + " blocks");
                    alone.craft.setLinearVelocity(Vec3.ZERO);
                })
                .thenWaitUntil(other::loaded)
                .thenExecute(other::spawn)
                .thenWaitUntil(other::ready)
                .thenExecute(other::seat)
                .thenExecuteFor(60, () -> {
                    alone.craft.setLinearVelocity(Vec3.ZERO);
                    other.craft.setLinearVelocity(Vec3.ZERO);
                })
                .thenExecute(() -> {
                    double first = alone.craft.distanceScale();
                    double second = other.craft.distanceScale();
                    double apart = alone.craft.transform().position().distanceTo(other.craft.transform().position());
                    EriniumSpace.LOGGER.info("probe scale: two craft {} blocks apart, distanceScale={} and {}", apart,
                            first, second);
                    physics.setDistanceScale(FLIGHT, DistanceScale.NONE);
                    alone.close();
                    other.close();
                    helper.assertTrue(Math.abs(first - 1) <= 0.5 && Math.abs(second - 1) <= 0.5,
                            apart + " blocks apart, scales " + first + " and " + second);
                })
                .thenSucceed();
    }

    /**
     * Deux engins venus de cases éloignées et posés côte à côte par téléportation passent à l'échelle 1 entre eux, celui
     * qui était à l'arrêt dès qu'il bouge, et retrouvent la leur séparés de nouveau : le rapprochement des véhicules
     * repose là-dessus.
     */
    @GameTest(template = "empty", batch = "axionTeleportScale", timeoutTicks = 1200)
    public static void probeScaleAfterTeleport(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        ServerLevel level = flight(helper);
        weightless(physics);
        physics.setDistanceScale(FLIGHT, new DistanceScale(20, DistanceScale.Axes.ALL, 2000, 4000));
        Probe first = new Probe(helper, level, new Vec3(50000.5, 150, 0.5), 8);
        Probe second = new Probe(helper, level, new Vec3(50000.5 + 16384, 150, 0.5), 8);
        Track one = new Track("resting craft once moving", first);
        Track two = new Track("arriving craft", second);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    first.loaded();
                    second.loaded();
                })
                .thenExecute(() -> {
                    first.spawn();
                    second.spawn();
                })
                .thenWaitUntil(() -> {
                    first.ready();
                    second.ready();
                })
                .thenExecute(() -> {
                    first.seat();
                    second.seat();
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    scales(helper, "far apart", first, second, 20);
                    move(second, new Vec3(50000.5, 150, 300.5));
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    EriniumSpace.LOGGER.info("probe teleport scale, both at rest 300 blocks apart: {} and {}",
                            first.craft.distanceScale(), second.craft.distanceScale());
                    first.craft.setLinearVelocity(new Vec3(100, 0, 0));
                    second.craft.setLinearVelocity(new Vec3(100, 0, 0));
                    one.start();
                    two.start();
                })
                .thenExecuteFor(20, () -> {
                    one.log();
                    two.log();
                })
                .thenExecute(() -> {
                    scales(helper, "moving 300 blocks apart", first, second, 1);
                    helper.assertTrue(one.blocks() > 80 && two.blocks() > 80,
                            "20 ticks at 100 m/s moved " + one.blocks() + " and " + two.blocks() + " blocks");
                    first.craft.setLinearVelocity(Vec3.ZERO);
                    second.craft.setLinearVelocity(Vec3.ZERO);
                    move(second, new Vec3(50000.5 + 16384, 150, 0.5));
                    first.craft.setLinearVelocity(new Vec3(20, 0, 0));
                    second.craft.setLinearVelocity(new Vec3(20, 0, 0));
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    scales(helper, "sent back", first, second, 20);
                    physics.setDistanceScale(FLIGHT, DistanceScale.NONE);
                    physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
                    first.close();
                    second.close();
                })
                .thenSucceed();
    }

    /** Un engin sans personne, figé, compte comme voisin : qui s'en approche passe à l'échelle 1. */
    @GameTest(template = "empty", batch = "axionHeldScale", timeoutTicks = 1200)
    public static void probeScaleNearAHeldCraft(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        ServerLevel level = flight(helper);
        weightless(physics);
        physics.setDistanceScale(FLIGHT, new DistanceScale(20, DistanceScale.Axes.ALL, 2000, 4000));
        Probe manned = new Probe(helper, level, new Vec3(70000.5, 150, 0.5), 8);
        Probe empty = new Probe(helper, level, new Vec3(70000.5 + 16384, 150, 0.5), 1);
        Track track = new Track("craft near a held one", manned);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    manned.loaded();
                    empty.loaded();
                })
                .thenExecute(() -> {
                    manned.spawn();
                    empty.spawn();
                })
                .thenWaitUntil(() -> {
                    manned.ready();
                    empty.ready();
                })
                .thenExecute(() -> {
                    manned.seat();
                    empty.craft.freeze("eriniumspace:unmanned");
                    disconnect(empty.player);
                    empty.player = null;
                })
                .thenIdle(40)
                .thenExecute(() -> move(manned, new Vec3(70000.5 + 16384, 150, 600.5)))
                .thenIdle(10)
                .thenExecute(() -> {
                    manned.craft.setLinearVelocity(new Vec3(100, 0, 0));
                    track.start();
                })
                .thenExecuteFor(20, track::log)
                .thenExecute(() -> {
                    double scale = manned.craft.distanceScale();
                    EriniumSpace.LOGGER.info("probe held: 600 blocks from a frozen unobserved craft, scale={}, held "
                            + "craft frozen={}", scale, empty.craft.freezeCauses());
                    physics.setDistanceScale(FLIGHT, DistanceScale.NONE);
                    physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
                    manned.close();
                    empty.close();
                    helper.assertTrue(Math.abs(scale - 1) <= 0.5, "near a held craft, scale " + scale);
                })
                .thenSucceed();
    }

    /** Téléporté en gardant son mouvement, un engin continue de voler : la vitesse lui reste, sans qu'on la redise. */
    @GameTest(template = "empty", batch = "axionTeleportFlight", timeoutTicks = 800)
    public static void probeFlightAfterTeleport(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        ServerLevel level = flight(helper);
        weightless(physics);
        physics.setDistanceScale(FLIGHT, new DistanceScale(20, DistanceScale.Axes.ALL, 2000, 4000));
        Probe probe = new Probe(helper, level, new Vec3(90000.5, 150, 0.5), 8);
        Track track = new Track("craft teleported while flying", probe);
        helper.startSequence()
                .thenWaitUntil(probe::loaded)
                .thenExecute(probe::spawn)
                .thenWaitUntil(probe::ready)
                .thenExecute(probe::seat)
                .thenIdle(40)
                .thenExecute(() -> probe.craft.setLinearVelocity(new Vec3(200, 0, 0)))
                .thenIdle(20)
                .thenExecute(() -> {
                    probe.hold(new Vec3(90000.5, 150, 8000.5));
                    Transform now = probe.craft.transform();
                    probe.craft.teleport(new Transform(new Vec3(90000.5, 150, 8000.5), now.rotation(), now.scale()),
                            false);
                    track.start();
                })
                .thenExecuteFor(20, track::log)
                .thenExecute(() -> {
                    Vec3 velocity = probe.craft.linearVelocity();
                    helper.assertTrue(velocity.x > 150 && track.blocks() > 8, "after the jump: velocity " + velocity
                            + ", " + track.blocks() + " blocks in 20 ticks");
                    helper.assertTrue(probe.player.isPassenger(), "the player got off");
                    physics.setDistanceScale(FLIGHT, DistanceScale.NONE);
                    physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
                    probe.close();
                })
                .thenSucceed();
    }

    /** Ce qu'un engin parcourt tick après tick, à côté de ce qu'il dit de son échelle. */
    private static final class Track {
        private final String name;
        private final Probe probe;
        private Vec3 from;
        private Vec3 last;
        private int tick;

        private Track(String name, Probe probe) {
            this.name = name;
            this.probe = probe;
        }

        private void start() {
            from = probe.craft.transform().position();
            last = from;
            tick = 0;
        }

        private void log() {
            Vec3 now = probe.craft.transform().position();
            EriniumSpace.LOGGER.info("probe {}, tick {}: {} blocks, distanceScale={}, speed={}", name, ++tick,
                    now.distanceTo(last), probe.craft.distanceScale(), probe.craft.linearVelocity().length());
            last = now;
        }

        private double blocks() {
            return probe.craft.transform().position().distanceTo(from);
        }
    }

    private static void weightless(PhysicsService physics) {
        physics.setEnvironment(FLIGHT, new DimensionEnvironment(DimensionEnvironment.Vector.ZERO,
                DimensionEnvironment.Vector.ZERO, new DimensionEnvironment.Air(0, 63, 8500, 288.15)));
    }

    private static void scales(GameTestHelper helper, String when, Probe first, Probe second, double expected) {
        double one = first.craft.distanceScale();
        double other = second.craft.distanceScale();
        double apart = first.craft.transform().position().distanceTo(second.craft.transform().position());
        EriniumSpace.LOGGER.info("probe teleport scale, {}: {} blocks apart, distanceScale={} and {}", when, apart,
                one, other);
        helper.assertTrue(Math.abs(one - expected) <= 0.5 && Math.abs(other - expected) <= 0.5,
                when + ": scales " + one + " and " + other + ", expected " + expected);
    }

    /** Tient les chunks de l'arrivée puis y saute. */
    private static void move(Probe probe, Vec3 to) {
        probe.hold(to);
        Transform now = probe.craft.transform();
        probe.craft.teleport(new Transform(to, now.rotation(), now.scale()), true);
    }

    /** Recopié dans un autre monde, un engin garde son identité, ses données, son énergie et ses variables. */
    @GameTest(template = "empty", batch = "axionWorldCopy", timeoutTicks = 800)
    public static void probeWorldCopy(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        ServerLevel from = flight(helper);
        ServerLevel to = helper.getLevel();
        Probe probe = new Probe(helper, from, new Vec3(4000.5, 150, 0.5), 1);
        Vec3 arrival = helper.absoluteVec(new Vec3(0.5, 60, 0.5));
        byte[] mine = "a vessel".getBytes(StandardCharsets.UTF_8);
        List<String> before = new ArrayList<>();
        ServerPlayer[] witness = new ServerPlayer[1];
        helper.startSequence()
                .thenWaitUntil(probe::loaded)
                .thenExecute(probe::spawn)
                .thenWaitUntil(probe::ready)
                .thenExecute(() -> {
                    Assembly craft = probe.craft;
                    helper.assertTrue(craft.customData().put(EriniumSpace.ID, mine), "custom data refused");
                    craft.variables().setBoolean("sport", true);
                    for (EnergyStore store : craft.energy().stores()) {
                        store.set(store.capacity() * 0.4);
                    }
                    craft.energy().setBattery(craft.energy().batteryCapacity() * 0.3);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    before.addAll(contents(probe.craft));
                    witness[0] = observer(helper, to, arrival.add(3, 0, 0));
                    UUID id = probe.craft.id();
                    probe.craft.entity().teleportTo(to, arrival.x, arrival.y, arrival.z, Set.of(), 0, 0);
                    EriniumSpace.LOGGER.info("probe copy: {} teleported, holding {}", id, before);
                })
                .thenWaitUntil(() -> {
                    Assembly copy = AxionApi.get().assemblies().byId(probe.craft.id()).orElse(null);
                    helper.assertTrue(copy != null && copy.isValid() && copy.entity().level() == to,
                            "not found in the arrival world: " + copy);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    UUID id = probe.craft.id();
                    Assembly copy = AxionApi.get().assemblies().byId(id).orElseThrow();
                    helper.assertTrue(AxionApi.get().assemblies().all(from).stream()
                            .noneMatch(a -> a.isValid() && a.id().equals(id)), "still in the departure world");
                    List<String> after = contents(copy);
                    EriniumSpace.LOGGER.info("probe copy: arrived holding {}", after);
                    boolean same = after.equals(before);
                    copy.remove();
                    disconnect(witness[0]);
                    probe.close();
                    helper.assertTrue(same, "contents " + before + " became " + after);
                })
                .thenSucceed();
    }

    /** Un joueur assis, déconnecté puis reconnecté, retrouve le même siège. */
    @GameTest(template = "empty", batch = "axionRelog", timeoutTicks = 800)
    public static void probeSeatSurvivesRelog(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Probe probe = new Probe(helper, helper.getLevel(), helper.absoluteVec(new Vec3(1.5, 3, 1.5)), 0);
        UUID[] ids = new UUID[2];
        ServerPlayer[] back = new ServerPlayer[1];
        helper.startSequence()
                .thenWaitUntil(probe::loaded)
                .thenExecute(probe::spawn)
                .thenWaitUntil(probe::ready)
                .thenExecute(probe::seat)
                .thenIdle(20)
                .thenExecute(() -> {
                    ids[0] = probe.craft.id();
                    ids[1] = probe.player.getUUID();
                    disconnect(probe.player);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    EriniumSpace.LOGGER.info("probe relog: while away, craft in the world: {}",
                            AxionApi.get().assemblies().byId(ids[0]).isPresent());
                    back[0] = TestPlayers.connected(helper, ids[1]);
                })
                .thenWaitUntil(() -> {
                    Assembly craft = AxionApi.get().assemblies().byId(ids[0]).orElse(null);
                    helper.assertTrue(craft != null && !craft.seats().isEmpty(), "craft not back");
                    Entity occupant = craft.occupant(SEAT).orElse(null);
                    helper.assertTrue(occupant == back[0], "seat holds " + occupant);
                })
                .thenExecute(() -> {
                    Assembly craft = AxionApi.get().assemblies().byId(ids[0]).orElseThrow();
                    EriniumSpace.LOGGER.info("probe relog: same seat after reconnecting");
                    craft.remove();
                    disconnect(back[0]);
                    probe.unforce();
                })
                .thenSucceed();
    }

    private static boolean skipped(GameTestHelper helper) {
        if (AxionBridge.ready()) {
            return false;
        }
        helper.succeed();
        return true;
    }

    private static ServerLevel flight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().getLevel(FLIGHT);
        helper.assertTrue(level != null, "no test_flight dimension");
        return level;
    }

    /** Sans joueur près de lui, tout corps dort. */
    private static ServerPlayer observer(GameTestHelper helper, ServerLevel level, Vec3 at) {
        ServerPlayer player = TestPlayers.connected(helper);
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = true;
        player.teleportTo(level, at.x, at.y, at.z, 0, 0);
        return player;
    }

    private static void disconnect(ServerPlayer player) {
        player.server.getPlayerList().remove(player);
    }

    private static List<String> contents(Assembly craft) {
        List<String> contents = new ArrayList<>();
        contents.add("data=" + craft.customData().get(EriniumSpace.ID)
                .map(bytes -> new String(bytes, StandardCharsets.UTF_8)).orElse(""));
        contents.add("sport=" + craft.variables().getBoolean("sport"));
        contents.add("battery=" + Math.round(craft.energy().battery() * 1000));
        for (EnergyStore store : craft.energy().stores()) {
            contents.add(store.name() + "=" + Math.round(store.amount() * 1000));
        }
        return contents;
    }

    /** Un engin d'exemple, son observateur et les chunks tenus le long de sa course. */
    private static final class Probe {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final Vec3 at;
        private final List<ChunkPos> forced = new ArrayList<>();
        private final int ahead;
        private Assembly craft;
        private ServerPlayer player;

        /** @param ahead le nombre de chunks tenus vers +x au-delà de celui de départ */
        private Probe(GameTestHelper helper, ServerLevel level, Vec3 at, int ahead) {
            this.helper = helper;
            this.level = level;
            this.at = at;
            this.ahead = ahead;
            load();
        }

        private void load() {
            hold(at);
        }

        private void hold(Vec3 around) {
            ChunkPos centre = new ChunkPos(BlockPos.containing(around));
            for (int x = -1; x <= ahead; x++) {
                for (int z = -1; z <= 1; z++) {
                    ChunkPos chunk = new ChunkPos(centre.x + x, centre.z + z);
                    if (level.setChunkForced(chunk.x, chunk.z, true)) {
                        forced.add(chunk);
                    }
                }
            }
        }

        private void loaded() {
            helper.assertTrue(level.isPositionEntityTicking(BlockPos.containing(at)), "chunk not loaded yet");
        }

        private void spawn() {
            player = observer(helper, level, at.add(0, 0, 6));
            craft = AxionApi.get().assemblies().spawn(level, BUGGY, at, new Quaternionf());
        }

        private void ready() {
            helper.assertTrue(craft.isValid() && !craft.seats().isEmpty() && craft.massProperties().isPresent(),
                    "craft not simulated yet");
        }

        private void seat() {
            SeatResult result = craft.seat(SEAT, player);
            helper.assertTrue(result.status() == SeatResult.Status.SEATED, "not seated: " + result.status());
        }

        private void unforce() {
            forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
            forced.clear();
        }

        private void close() {
            if (craft != null && craft.isValid()) {
                craft.remove();
            }
            if (player != null) {
                disconnect(player);
            }
            unforce();
        }
    }
}
