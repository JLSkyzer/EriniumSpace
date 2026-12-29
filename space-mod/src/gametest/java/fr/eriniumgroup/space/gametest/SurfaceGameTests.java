package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.surfaces.SurfaceLifecycle;
import fr.eriniumgroup.space.api.surfaces.SurfaceState;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.dimensions.DimensionRecord;
import fr.eriniumgroup.space.core.dimensions.Origin;
import fr.eriniumgroup.space.core.universe.SurfaceStates;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les mondes des surfaces d'astres, créés à la demande (M22, lot 3, tâche 10) : l'état d'une surface, sa création par un
 * modèle de data pack, le terrain qui suit la graine, un trajet ou un joueur qui la demande, le déchargement au repos et le
 * retour des blocs, ce qui retient un monde, un fournisseur dont le mod manque, {@code keep_loaded}, et une surface de data
 * pack qui se comporte comme avant. Chaque essai a ses astres et ses mondes, qu'il retire à la fin. Ceux qui règlent
 * {@code dimensions.unloadIdleSeconds} ont leur lot : le réglage vaut pour tous les mondes de surface.
 *
 * <p>Les essais qui touchent aux entrailles du serveur (approche d'un véhicule en vol, travail de pose, reprise de l'état) sont
 * dans {@code SurfaceInternalsGameTests}, du paquet du serveur.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SurfaceGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id MOON = new Id(EriniumSpace.ID, "moon");
    static final Id TEMPLATE = new Id(EriniumSpace.ID, "seed_probe");
    private static final ResourceLocation SKY = new ResourceLocation(EriniumSpace.ID, "test_sky");
    private static final DefinitionRef BUGGY = new DefinitionRef(new ResourceLocation("axion", "example/buggy"));
    private static final BlockPos GOLD = new BlockPos(8, 10, 8);
    private static final List<BlockPos> CENTRE = List.of(new BlockPos(8, 64, 8));

    private SurfaceGameTests() {
    }

    // Aides

    /** Un échec qui n'est pas une assertion arrêterait tout le serveur d'essai : on le rend en échec de l'essai. */
    static Runnable guard(Runnable step) {
        return () -> {
            try {
                step.run();
            } catch (GameTestAssertException e) {
                throw e;
            } catch (RuntimeException | AssertionError e) {
                throw new GameTestAssertException(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        };
    }

    static void check(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }

    static <T> T get(CompletableFuture<T> future) {
        if (!future.isDone()) {
            throw new GameTestAssertException("the request is not done");
        }
        try {
            return future.join();
        } catch (CompletionException | java.util.concurrent.CancellationException e) {
            throw new GameTestAssertException("the request failed: " + (e.getCause() == null ? e : e.getCause()));
        }
    }

    static void done(CompletableFuture<?> future, String what) {
        check(future.isDone(), what + " is not done yet");
    }

    static Throwable failure(CompletableFuture<?> future) {
        check(future.isDone(), "the request is not done");
        check(future.isCompletedExceptionally(), "the request did not fail");
        try {
            future.join();
        } catch (CompletionException e) {
            return e.getCause();
        } catch (java.util.concurrent.CancellationException e) {
            return e;
        }
        throw new AssertionError("a failed request returned");
    }

    static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    static SpaceService service(GameTestHelper helper) {
        return SpaceApi.require(server(helper));
    }

    /** La clé du monde de la surface d'un astre d'essai. */
    static Id world(String name) {
        return new Id(EriniumSpace.ID, "surf_" + name);
    }

    static net.minecraft.resources.ResourceKey<Level> key(String name) {
        return Worlds.key("surf_" + name);
    }

    static Id rockId(String name) {
        return new Id(EriniumSpace.ID, "test_rock_" + name);
    }

    /** Un astre d'essai, fils de la maison, dont la surface demande son monde à un modèle. */
    static Body rock(String name, Consumer<Surface.Builder> more) {
        Surface.Builder surface = Surface.builder(Surface.MAIN, world(name)).box(new Box(-200, 0, -200, 200, 255, 200))
                .heights(120, 200).template(TEMPLATE);
        more.accept(surface);
        return Body.builder(rockId(name)).radius(1000).parent(HOME).surface(surface.build()).build();
    }

    /** Remet l'astre et son monde en l'état d'avant l'essai. */
    static void clean(SpaceService service, String name) {
        try {
            service.vessels().all().stream().filter(vessel -> vessel.state() instanceof VesselState.Landed landed
                    && landed.body().equals(rockId(name))
                    || vessel.state() instanceof VesselState.Travelling leg && leg.to().asSurface()
                            .map(point -> point.body().equals(rockId(name))).orElse(false))
                    .forEach(vessel -> service.vessels().remove(vessel.id()));
        } finally {
            service.bodies().remove(rockId(name), fr.eriniumgroup.space.api.bodies.RemovalPolicy.REATTACH_TO_PARENT);
            service.dimensions().remove(key(name));
            fr.eriniumgroup.space.server.SurfaceInternalsGameTests.forget(rockId(name));
        }
    }

    private static SurfaceState state(GameTestHelper helper, String name) {
        return service(helper).surfaces().state(rockId(name), Surface.MAIN);
    }

    private static Optional<DimensionRecord> record(String name) {
        return SpaceServer.get().dimensionRecords().get(world(name));
    }

    /** Les réglages d'un essai : le repos après {@code seconds} secondes, ou jamais. */
    private static GameTestSequence start(GameTestHelper helper, int idleSeconds) {
        return helper.startSequence()
                .thenExecute(guard(() -> {
                    Settings.reset();
                    Settings.hold(SpaceConfig.UNLOAD_IDLE_SECONDS, idleSeconds);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2);
    }

    private static String holding(String name) {
        return fr.eriniumgroup.space.server.SurfaceInternalsGameTests.holding(rockId(name));
    }

    private static void held(Chunks.Await await, ServerLevel level) {
        level.setChunkForced(0, 0, true);
        await.until(level, CENTRE);
    }

    /**
     * Une prise de chunks sur le monde d'un essai qui règle le repos à une seconde : seule une prise retient un monde
     * (un chunk forcé, non), et sans elle le monde pourrait se décharger pendant que l'essai attend ses chunks.
     */
    private static ChunkHold pin(SpaceService service, String name) {
        return service.chunks().request(world(name)).chunks(0, 0, 0, 0).owner(UUID.randomUUID()).hold();
    }

    // Créer

    /** Une surface qui nomme un modèle n'a pas de monde ; le demander le crée, une seule fois, avec sa graine et son arrivée. */
    @GameTest(template = "empty", batch = "surfaceIdleNever", timeoutTicks = 600)
    public static void aTemplateSurfaceIsCreatedOnPrepare(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[2];
        start(helper, 0)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("create", surface -> surface.seed(4242).arrival(12, -7))));
                    SurfaceState before = state(helper, "create");
                    check(before.lifecycle() == SurfaceLifecycle.GENERABLE && !before.loaded() && !before.unloadable(),
                            "the surface starts as " + before);
                    check(server.getLevel(key("create")) == null && record("create").isEmpty(),
                            "a world exists before anyone asked for it");
                    made[0] = service.surfaces().prepare(rockId("create"), Surface.MAIN);
                    made[1] = service.surfaces().prepare(rockId("create"), Surface.MAIN);
                    check(made[0] == made[1], "two requests for one surface gave two futures");
                    check(!made[0].isDone(), "the world was made in the stack of the caller");
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(made[0]);
                    check(server.getLevel(key("create")) == level, "the prepared world is not the server's");
                    check(level.getSeed() == 4242L, "the seed reads " + level.getSeed());
                    BlockPos spawn = level.getSharedSpawnPos();
                    check(spawn.getX() == 12 && spawn.getY() == 120 && spawn.getZ() == -7, "the spawn is " + spawn);
                    SurfaceState after = state(helper, "create");
                    check(after.lifecycle() == SurfaceLifecycle.GENERATED && after.loaded(), "the state is " + after);
                    DimensionRecord record = record("create").orElseThrow(() -> new GameTestAssertException("no record"));
                    check(record.origin() == Origin.CREATED, "the world is " + record.origin());
                    check(get(service.surfaces().prepare(rockId("create"), Surface.MAIN)) == level,
                            "preparing a loaded surface gave another world");
                    clean(service, "create");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Deux astres du même modèle ont chacun leur graine, donc leur terrain. */
    @GameTest(template = "empty", batch = "surfaceTerrain", timeoutTicks = 1200)
    public static void twoBodiesOneTemplateTwoTerrains(GameTestHelper helper) {
        SpaceService service = service(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[2];
        Chunks.Await awaitA = new Chunks.Await(helper);
        Chunks.Await awaitB = new Chunks.Await(helper);
        String[] prints = new String[2];
        start(helper, 0)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("terrain_a", surface -> {
                    }), rock("terrain_b", surface -> {
                    })));
                    made[0] = service.surfaces().prepare(rockId("terrain_a"), Surface.MAIN);
                    made[1] = service.surfaces().prepare(rockId("terrain_b"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> {
                    done(made[0], "the first preparation");
                    done(made[1], "the second preparation");
                }))
                .thenExecute(guard(() -> {
                    for (CompletableFuture<ServerLevel> future : made) {
                        get(future).setChunkForced(0, 0, true);
                        get(future).setChunkForced(1, 0, true);
                    }
                }))
                .thenWaitUntil(guard(() -> {
                    awaitA.until(get(made[0]), List.of(new BlockPos(8, 64, 8), new BlockPos(24, 64, 8)));
                    awaitB.until(get(made[1]), List.of(new BlockPos(8, 64, 8), new BlockPos(24, 64, 8)));
                }))
                .thenExecute(guard(() -> {
                    prints[0] = DimensionProbeGameTests.fingerprint(get(made[0]));
                    prints[1] = DimensionProbeGameTests.fingerprint(get(made[1]));
                    check(get(made[0]).getSeed() != get(made[1]).getSeed(), "two bodies got the seed "
                            + get(made[0]).getSeed());
                    check(!prints[0].equals(prints[1]), "two seeds gave the same terrain: " + prints[0]);
                    for (CompletableFuture<ServerLevel> future : made) {
                        get(future).setChunkForced(0, 0, false);
                        get(future).setChunkForced(1, 0, false);
                    }
                    clean(service, "terrain_a");
                    clean(service, "terrain_b");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un trajet vers un point de surface sans monde est permis, prépare le monde au départ et attend son arrivée. */
    @GameTest(template = "empty", batch = "surfaceIdleNever", timeoutTicks = 600)
    public static void aTravelToASurfacePointPreparesItAtDeparture(GameTestHelper helper) {
        SpaceService service = service(helper);
        Vessel[] ship = new Vessel[1];
        Destination[] to = new Destination[1];
        start(helper, 0)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("trip", surface -> {
                    })));
                    ship[0] = service.vessels().request(TestDeclarations.HULL).at(Destination.orbit(HOME)).create();
                    to[0] = Destination.surface(rockId("trip"), Surface.MAIN, 40, -24);
                    check(service.vessels().estimate(ship[0].id(), to[0]).isPresent(),
                            "no estimate for a point of a surface the engine can make");
                    check(server(helper).getLevel(key("trip")) == null, "an estimate made the world");
                    service.vessels().travel(ship[0].id(), to[0]);
                    VesselState.Travelling leg = (VesselState.Travelling) service.vessels().get(ship[0].id()).orElseThrow()
                            .state();
                    // L'heure passe jusqu'à l'arrivée, avant que le monde existe : le véhicule attend, il n'est pas laissé à côté.
                    var clock = SpaceServer.get().simulation().clock();
                    clock.advance(Math.max(0, leg.arrival() - clock.time()) / clock.rate() + 1);
                    SpaceServer.get().finishTrips();
                    check(service.vessels().get(ship[0].id()).orElseThrow().state() instanceof VesselState.Travelling,
                            "the trip ended before the world existed");
                }))
                .thenWaitUntil(guard(() -> check(server(helper).getLevel(key("trip")) != null,
                        "the world is not made yet")))
                .thenExecute(guard(() -> SpaceServer.get().finishTrips()))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    VesselState state = service.vessels().get(ship[0].id()).orElseThrow().state();
                    check(state instanceof VesselState.Landed landed && landed.body().equals(rockId("trip"))
                            && landed.at().dimension().equals(world("trip")), "the vessel is " + state);
                    check(state(helper, "trip").lifecycle() == SurfaceLifecycle.GENERATED, "the surface is not generated");
                    clean(service, "trip");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Modifier

    /** Un bloc qu'un joueur pose ou casse dans le pavé d'une surface la rend modifiée ; un bloc posé par le code, non. */
    @GameTest(template = "empty", batch = "surfaceIdleNever", timeoutTicks = 800)
    public static void aPlayersBlockMakesTheSurfaceModified(GameTestHelper helper) {
        SpaceService service = service(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        Chunks.Await await = new Chunks.Await(helper);
        ServerPlayer[] player = new ServerPlayer[1];
        start(helper, 0)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("player", surface -> {
                    })));
                    made[0] = service.surfaces().prepare(rockId("player"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenWaitUntil(guard(() -> held(await, get(made[0]))))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(made[0]);
                    level.setBlock(GOLD, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                    check(state(helper, "player").lifecycle() == SurfaceLifecycle.GENERATED,
                            "a block set by code made the surface modified");
                    player[0] = TestPlayers.connected(helper);
                    BlockState gold = level.getBlockState(GOLD);
                    // Hors du pavé de la surface : sans effet.
                    MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, new BlockPos(900, 10, 900), gold,
                            player[0]));
                    check(state(helper, "player").lifecycle() == SurfaceLifecycle.GENERATED,
                            "a block outside the box made the surface modified");
                    MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, GOLD, gold, player[0]));
                    check(state(helper, "player").lifecycle() == SurfaceLifecycle.MODIFIED,
                            "a block broken by a player left the surface " + state(helper, "player"));
                    level.setChunkForced(0, 0, false);
                    clean(service, "player");
                    server(helper).getPlayerList().remove(player[0]);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Une surface modifiée garde son état, son monde et ses blocs : déchargée au repos, elle revient telle qu'elle était. */
    @GameTest(template = "empty", batch = "surfaceIdleShort", timeoutTicks = 1500)
    public static void aModifiedSurfaceIsNeverRemovedNorRegenerated(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[2];
        Chunks.Await await = new Chunks.Await(helper);
        Chunks.Await again = new Chunks.Await(helper);
        long[] seed = new long[1];
        ChunkHold[] pinned = new ChunkHold[2];
        start(helper, 1)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("modified", surface -> {
                    })));
                    made[0] = service.surfaces().prepare(rockId("modified"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> pinned[0] = pin(service, "modified")))
                .thenWaitUntil(guard(() -> held(await, get(made[0]))))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(made[0]);
                    seed[0] = level.getSeed();
                    level.setBlock(GOLD, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                    service.surfaces().markModified(rockId("modified"), Surface.MAIN);
                    check(state(helper, "modified").lifecycle() == SurfaceLifecycle.MODIFIED, "not modified");
                    level.setChunkForced(0, 0, false);
                    service.chunks().release(pinned[0].id());
                }))
                // Le repos : une seconde sans rien qui la retienne, et le monde est déchargé, sauvegardé.
                .thenWaitUntil(guard(() -> check(server.getLevel(key("modified")) == null,
                        "the world is still loaded: " + holding("modified"))))
                .thenExecute(guard(() -> {
                    SurfaceState unloaded = state(helper, "modified");
                    check(unloaded.lifecycle() == SurfaceLifecycle.MODIFIED && !unloaded.loaded(),
                            "an unloaded modified surface is " + unloaded);
                    check(record("modified").isPresent(), "the record of the world is gone");
                    made[1] = service.surfaces().prepare(rockId("modified"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[1], "the second preparation")))
                .thenExecute(guard(() -> {
                    pinned[1] = pin(service, "modified");
                    get(made[1]).setChunkForced(0, 0, true);
                }))
                .thenWaitUntil(guard(() -> again.until(get(made[1]), CENTRE)))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(made[1]);
                    service.chunks().release(pinned[1].id());
                    check(level.getBlockState(GOLD).is(Blocks.GOLD_BLOCK), "the block did not come back: "
                            + level.getBlockState(GOLD));
                    check(level.getSeed() == seed[0], "the seed changed: " + level.getSeed());
                    check(state(helper, "modified").lifecycle() == SurfaceLifecycle.MODIFIED, "the state fell back");
                    level.setChunkForced(0, 0, false);
                    clean(service, "modified");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Décharger

    /** Rien qui la retienne : le monde se décharge au repos et revient sur demande, ses blocs gardés. */
    @GameTest(template = "empty", batch = "surfaceIdleShort", timeoutTicks = 1500)
    public static void unloadAtRestAndReloadOnDemand(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[2];
        Chunks.Await await = new Chunks.Await(helper);
        Chunks.Await again = new Chunks.Await(helper);
        ChunkHold[] pinned = new ChunkHold[2];
        start(helper, 1)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("rest", surface -> {
                    })));
                    made[0] = service.surfaces().prepare(rockId("rest"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> pinned[0] = pin(service, "rest")))
                .thenWaitUntil(guard(() -> held(await, get(made[0]))))
                .thenExecute(guard(() -> {
                    get(made[0]).setBlock(GOLD, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                    get(made[0]).setChunkForced(0, 0, false);
                    service.chunks().release(pinned[0].id());
                    check(state(helper, "rest").unloadable(), "an idle world is not unloadable: " + state(helper, "rest"));
                }))
                .thenWaitUntil(guard(() -> check(server.getLevel(key("rest")) == null,
                        "the world is still loaded: " + holding("rest"))))
                .thenExecute(guard(() -> {
                    SurfaceState unloaded = state(helper, "rest");
                    check(unloaded.lifecycle() == SurfaceLifecycle.GENERATED && !unloaded.loaded()
                            && !unloaded.unloadable(), "the unloaded surface is " + unloaded);
                    made[1] = service.surfaces().prepare(rockId("rest"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[1], "the second preparation")))
                .thenExecute(guard(() -> {
                    pinned[1] = pin(service, "rest");
                    get(made[1]).setChunkForced(0, 0, true);
                }))
                .thenWaitUntil(guard(() -> again.until(get(made[1]), CENTRE)))
                .thenExecute(guard(() -> {
                    check(get(made[1]).getBlockState(GOLD).is(Blocks.GOLD_BLOCK), "the block was lost");
                    get(made[1]).setChunkForced(0, 0, false);
                    service.chunks().release(pinned[1].id());
                    clean(service, "rest");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un joueur, une prise de chunks, un véhicule posé : le monde n'est pas déchargeable, ni au repos ni sur demande. */
    @GameTest(template = "empty", batch = "surfaceIdleNever", timeoutTicks = 1500)
    public static void aBusyWorldIsNotUnloadable(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        CompletableFuture<Boolean>[] refused = new CompletableFuture[3];
        ServerPlayer[] player = new ServerPlayer[1];
        ChunkHold[] hold = new ChunkHold[1];
        Vessel[] landed = new Vessel[1];
        UUID owner = UUID.randomUUID();
        start(helper, 0)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("busy", surface -> {
                    })));
                    made[0] = service.surfaces().prepare(rockId("busy"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    check(state(helper, "busy").unloadable(), "an idle world is not unloadable");
                    // Une prise de chunks.
                    hold[0] = service.chunks().request(world("busy")).chunks(0, 0, 0, 0).owner(owner).hold();
                    SurfaceState held = state(helper, "busy");
                    check(!held.unloadable() && held.loaded(), "a held world is " + held);
                    refused[0] = service.surfaces().unload(rockId("busy"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(refused[0], "the unload held")))
                .thenExecute(guard(() -> {
                    check(!get(refused[0]) && server.getLevel(key("busy")) != null, "a held world was unloaded");
                    service.chunks().release(hold[0].id());
                    check(state(helper, "busy").unloadable(), "the world is not free after the release");
                    // Un joueur.
                    player[0] = TestPlayers.connected(helper);
                    player[0].teleportTo(get(made[0]), 8.5, 70, 8.5, 0, 0);
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    check(!state(helper, "busy").unloadable(), "a world with a player is unloadable");
                    refused[1] = service.surfaces().unload(rockId("busy"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(refused[1], "the unload with a player")))
                .thenExecute(guard(() -> {
                    check(!get(refused[1]) && server.getLevel(key("busy")) != null, "a world with a player was unloaded");
                    player[0].teleportTo(helper.getLevel(), 1.5, 3, 1.5, 0, 0);
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    check(state(helper, "busy").unloadable(), "the world is not free after the player left");
                    // Un véhicule posé sur la surface.
                    landed[0] = service.vessels().request(TestDeclarations.HULL)
                            .landed(rockId("busy"), Surface.MAIN, new fr.eriniumgroup.space.core.coordinates.WorldPos(
                                    world("busy"), new Vec3d(5.5, 100, 5.5),
                                    fr.eriniumgroup.space.core.coordinates.Quat.IDENTITY)).create();
                    check(!state(helper, "busy").unloadable(), "a world with a landed vehicle is unloadable");
                    refused[2] = service.surfaces().unload(rockId("busy"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(refused[2], "the unload with a vehicle")))
                .thenExecute(guard(() -> {
                    check(!get(refused[2]) && server.getLevel(key("busy")) != null, "a world with a vehicle was unloaded");
                    server.getPlayerList().remove(player[0]);
                    clean(service, "busy");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** {@code keep_loaded} : jamais déchargée, ni au repos ni sur demande ; un monde de data pack non plus. */
    @GameTest(template = "empty", batch = "surfaceIdleShort", timeoutTicks = 1500)
    public static void keepLoadedIsRespected(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        CompletableFuture<Boolean>[] asked = new CompletableFuture[1];
        start(helper, 1)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("kept", surface -> surface.keepLoaded(true))));
                    made[0] = service.surfaces().prepare(rockId("kept"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                // Dix fois le repos demandé.
                .thenIdle(200)
                .thenExecute(guard(() -> {
                    check(server.getLevel(key("kept")) != null, "a keep_loaded world was unloaded at rest");
                    SurfaceState kept = state(helper, "kept");
                    check(kept.loaded() && !kept.unloadable(), "the keep_loaded surface is " + kept);
                    asked[0] = service.surfaces().unload(rockId("kept"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(asked[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(!get(asked[0]) && server.getLevel(key("kept")) != null, "a keep_loaded world was unloaded");
                    clean(service, "kept");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Fournisseurs

    /**
     * Le mod d'un fournisseur manque : une surface qui n'a pas encore son monde reste à créer, sans rien casser ; celle dont le
     * monde existe déjà se rouvre sans lui, ses blocs gardés.
     */
    @GameTest(template = "empty", batch = "surfaceIdleNever", timeoutTicks = 1500)
    public static void aMissingProviderModKeepsTheSurface(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        Id gone = new Id("gone", "terrain");
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[3];
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        Chunks.Await await = new Chunks.Await(helper);
        Chunks.Await again = new Chunks.Await(helper);
        start(helper, 0)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("provider_new", surface -> surface.template(TEMPLATE)
                            .provider(gone))));
                    made[0] = service.surfaces().prepare(rockId("provider_new"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the first request")))
                .thenExecute(guard(() -> {
                    Throwable error = failure(made[0]);
                    check(error instanceof SpaceRefusedException refused && refused.reason().path().equals("unreachable"),
                            "expected unreachable, got " + error);
                    check(error.getMessage().contains("gone:terrain"), "the refusal does not name the provider: "
                            + error.getMessage());
                    SurfaceState state = state(helper, "provider_new");
                    check(state.lifecycle() == SurfaceLifecycle.GENERABLE && !state.loaded(), "the surface is " + state);
                    check(record("provider_new").isEmpty() && server.getLevel(key("provider_new")) == null,
                            "a refused preparation left a world");
                    clean(service, "provider_new");
                    // Une surface dont le monde existe : son fournisseur disparaît, elle se rouvre quand même.
                    service.bodies().put(List.of(rock("provider_old", surface -> {
                    })));
                    made[1] = service.surfaces().prepare(rockId("provider_old"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[1], "the preparation")))
                .thenWaitUntil(guard(() -> held(await, get(made[1]))))
                .thenExecute(guard(() -> {
                    get(made[1]).setBlock(GOLD, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                    service.surfaces().markModified(rockId("provider_old"), Surface.MAIN);
                    get(made[1]).setChunkForced(0, 0, false);
                    unloaded[0] = service.surfaces().unload(rockId("provider_old"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(get(unloaded[0]) && server.getLevel(key("provider_old")) == null, "the world did not unload");
                    // Le même astre, redéfini avec un fournisseur que personne ne déclare.
                    service.bodies().put(List.of(rock("provider_old", surface -> surface.provider(gone))));
                    made[2] = service.surfaces().prepare(rockId("provider_old"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[2], "the reopening")))
                .thenExecute(guard(() -> get(made[2]).setChunkForced(0, 0, true)))
                .thenWaitUntil(guard(() -> again.until(get(made[2]), CENTRE)))
                .thenExecute(guard(() -> {
                    check(get(made[2]).getBlockState(GOLD).is(Blocks.GOLD_BLOCK), "the block was lost");
                    check(state(helper, "provider_old").lifecycle() == SurfaceLifecycle.MODIFIED, "the state fell back");
                    get(made[2]).setChunkForced(0, 0, false);
                    clean(service, "provider_old");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Data pack

    /** Une surface dont le monde est de data pack : état connu, rien à créer, rien à décharger, comme avant. */
    /** Une loi déclarée qui change remplace celle qu'elle avait posée ; celle qu'un opérateur a mise reste. */
    @GameTest(template = "empty", batch = "surfaceIdleNever", timeoutTicks = 900)
    public static void aChangedDeclaredLawReplacesTheOneItLaid(GameTestHelper helper) {
        SpaceService service = service(helper);
        Id fixed = new Id(EriniumSpace.ID, "fixed");
        Id still = new Id(EriniumSpace.ID, "fixed_weather");
        java.util.function.LongFunction<Body> noon = time -> rock("laws", surface -> surface
                .clock(new fr.eriniumgroup.space.core.bodies.LawRef(fixed, "{\"time\":" + time + "}")));
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        start(helper, 0)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(noon.apply(1_000)));
                    made[0] = service.surfaces().prepare(rockId("laws"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    check(get(made[0]).getDayTime() == 1_000, "the declared day is " + get(made[0]).getDayTime());
                    service.bodies().put(List.of(noon.apply(2_000)));
                }))
                .thenWaitUntil(guard(() -> check(get(made[0]).getDayTime() == 2_000,
                        "the changed declaration is ignored: " + get(made[0]).getDayTime())))
                .thenExecute(guard(() -> {
                    net.minecraft.nbt.CompoundTag params = new net.minecraft.nbt.CompoundTag();
                    params.putLong("time", 5_000);
                    service.dimensions().setClock(key("laws"), fixed, params);
                    service.bodies().put(List.of(noon.apply(3_000)));
                }))
                .thenIdle(60)
                .thenExecute(guard(() -> {
                    check(get(made[0]).getDayTime() == 5_000, "the operator's clock was replaced: " + get(made[0]).getDayTime());
                    // L'opérateur le retire : la déclaration suivante reprend la main, puis disparaît avec sa loi.
                    service.dimensions().setClock(key("laws"), null, new net.minecraft.nbt.CompoundTag());
                    service.bodies().put(List.of(noon.apply(4_000)));
                }))
                .thenWaitUntil(guard(() -> check(get(made[0]).getDayTime() == 4_000, "not laid again")))
                .thenExecute(guard(() -> service.bodies().put(List.of(rock("laws", surface -> surface
                        .weather(new fr.eriniumgroup.space.core.bodies.LawRef(still, "{}")))))))
                .thenWaitUntil(guard(() -> {
                    var info = service.dimensions().info(key("laws")).orElseThrow();
                    check(info.clock().isEmpty(), "the removed declaration left its clock: " + info.clock());
                    check(info.weather().equals(java.util.Optional.of(still)), "the weather is " + info.weather());
                }))
                .thenExecute(guard(() -> service.bodies().put(List.of(rock("laws", surface -> {
                })))))
                .thenWaitUntil(guard(() -> check(service.dimensions().info(key("laws")).orElseThrow().weather().isEmpty(),
                        "the removed declaration left its weather")))
                .thenExecute(guard(() -> clean(service, "laws")))
                .thenIdle(3)
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "surfaceIdleNever", timeoutTicks = 200)
    public static void anExistingDatapackSurfaceBehavesAsBefore(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] asked = new CompletableFuture[1];
        CompletableFuture<Boolean>[] unload = new CompletableFuture[1];
        start(helper, 0)
                .thenExecute(guard(() -> {
                    SurfaceState state = service.surfaces().state(MOON, Surface.MAIN);
                    check(state.loaded() && !state.unloadable() && state.lifecycle() != SurfaceLifecycle.GENERABLE,
                            "the datapack surface is " + state);
                    ServerLevel moon = server.getLevel(Worlds.key("moon"));
                    asked[0] = service.surfaces().prepare(MOON, Surface.MAIN);
                    check(asked[0].isDone() && get(asked[0]) == moon, "preparing a datapack world made another");
                    unload[0] = service.surfaces().unload(MOON, Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(unload[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(!get(unload[0]) && server.getLevel(Worlds.key("moon")) != null, "a datapack world was unloaded");
                    boolean unknown = false;
                    try {
                        service.surfaces().state(MOON, new Id(EriniumSpace.ID, "no_such_surface"));
                    } catch (IllegalArgumentException e) {
                        unknown = true;
                    }
                    check(unknown, "an unknown surface has a state");
                }))
                .thenSucceed();
    }

    /**
     * Les trois états de l'API sont les trois étapes que le cœur écrit : le nom de l'un lit l'autre, et l'ordre est celui de
     * l'étape plus un (GENERABLE est avant toutes, il n'est jamais écrit). {@code valueOf} lève si le nom manque : c'est ce
     * qu'on attrape, pas un {@code null} qu'il ne rend jamais.
     */
    @GameTest(template = "empty", batch = "surfaceIdleNever", timeoutTicks = 50)
    public static void theLifecycleNamesAreTheStoredStages(GameTestHelper helper) {
        for (SurfaceStates.Stage stage : SurfaceStates.Stage.values()) {
            SurfaceLifecycle lifecycle;
            try {
                lifecycle = SurfaceLifecycle.valueOf(stage.name());
            } catch (IllegalArgumentException e) {
                throw new GameTestAssertException(stage + " has no lifecycle");
            }
            check(lifecycle.ordinal() == stage.ordinal() + 1, stage + " is at " + stage.ordinal() + " but " + lifecycle
                    + " at " + lifecycle.ordinal());
        }
        check(SurfaceLifecycle.GENERABLE.ordinal() == 0, "GENERABLE is not the first state");
        check(SurfaceLifecycle.values().length == SurfaceStates.Stage.values().length + 1, "the lifecycle has "
                + SurfaceLifecycle.values().length + " values for " + SurfaceStates.Stage.values().length + " stages");
        helper.succeed();
    }

    // Ce qui retient un monde, au repos (repos réglé à une seconde : si rien ne retenait, il se déchargerait)

    /**
     * Un monde qui porte des prises de chunks n'est pas déchargé AU REPOS : la décision de Killian du 26/12 (« décharger un
     * monde qui porte des retenues de chunks = refusé ») vaut pour le déchargement automatique comme pour la demande. La
     * prise rendue, il se décharge.
     */
    @GameTest(template = "empty", batch = "surfaceIdleShort", timeoutTicks = 1500)
    public static void aWorldHoldingChunksIsNotUnloadedAtRest(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        ChunkHold[] hold = new ChunkHold[1];
        ServerLevel[] level = new ServerLevel[1];
        start(helper, 1)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("held_rest", surface -> {
                    })));
                    made[0] = service.surfaces().prepare(rockId("held_rest"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    level[0] = get(made[0]);
                    hold[0] = pin(service, "held_rest");
                }))
                // Trois secondes : le repos d'une seconde et deux tours de surveillance sont passés.
                .thenIdle(70)
                .thenExecute(guard(() -> {
                    check(server.getLevel(key("held_rest")) == level[0], "a world with a chunk hold was unloaded at rest");
                    check(!state(helper, "held_rest").unloadable(), "a held world is unloadable");
                    service.chunks().release(hold[0].id());
                }))
                .thenWaitUntil(guard(() -> check(server.getLevel(key("held_rest")) == null,
                        "the world is still loaded after the hold was released: " + holding("held_rest"))))
                .thenExecute(guard(() -> clean(service, "held_rest")))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Un véhicule en route vers la surface, puis posé dessus, la retient au repos ; parti, elle se décharge. Le véhicule peut
     * avoir fini sa route à l'instant où le monde est prêt : l'un et l'autre état retiennent.
     */
    @GameTest(template = "empty", batch = "surfaceIdleShort", timeoutTicks = 2000)
    public static void aVehicleOnItsWayOrLandedKeepsTheWorldAtRest(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        Vessel[] ship = new Vessel[1];
        ServerLevel[] level = new ServerLevel[1];
        start(helper, 1)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("kept_by_trip", surface -> {
                    })));
                    ship[0] = service.vessels().request(TestDeclarations.HULL).at(Destination.orbit(HOME)).create();
                    service.vessels().travel(ship[0].id(), Destination.surface(rockId("kept_by_trip"), Surface.MAIN, 40, -24));
                }))
                .thenWaitUntil(guard(() -> check(server.getLevel(key("kept_by_trip")) != null, "the world is not made yet")))
                .thenExecute(guard(() -> level[0] = server.getLevel(key("kept_by_trip"))))
                .thenIdle(70)
                .thenExecute(guard(() -> {
                    check(server.getLevel(key("kept_by_trip")) == level[0], "the world of a vehicle on its way (or arrived) was "
                            + "unloaded at rest");
                    VesselState now = service.vessels().get(ship[0].id()).orElseThrow().state();
                    check(now instanceof VesselState.Travelling || now instanceof VesselState.Landed, "the vehicle is " + now);
                    // Arrivé, il est posé : la retenue ne change pas.
                    var clock = SpaceServer.get().simulation().clock();
                    if (now instanceof VesselState.Travelling leg) {
                        clock.advance(Math.max(0, leg.arrival() - clock.time()) / clock.rate() + 1);
                        SpaceServer.get().finishTrips();
                    }
                }))
                .thenIdle(70)
                .thenExecute(guard(() -> {
                    check(server.getLevel(key("kept_by_trip")) == level[0], "the world of a landed vehicle was unloaded at rest");
                    check(service.vessels().get(ship[0].id()).orElseThrow().state() instanceof VesselState.Landed,
                            "the vehicle is not landed");
                    service.vessels().remove(ship[0].id());
                }))
                .thenWaitUntil(guard(() -> check(server.getLevel(key("kept_by_trip")) == null,
                        "the world stayed loaded after its vehicle left: " + holding("kept_by_trip"))))
                .thenExecute(guard(() -> clean(service, "kept_by_trip")))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Le monde qu'un mod a créé pour une surface sans modèle ni fournisseur est à ce mod : le moteur ne le décharge pas tout
     * seul (les docs disent « modèle ou fournisseur »), alors qu'il décharge au même moment celui d'une surface à modèle.
     * Sur demande explicite, il le décharge encore.
     */
    @GameTest(template = "empty", batch = "surfaceIdleShort", timeoutTicks = 1500)
    public static void aWorldTheEngineDoesNotMakeForASurfaceIsNotUnloadedAtRest(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel> bare = service.dimensions().create(key("bare"), Worlds.stem(server, SKY), 31L);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        CompletableFuture<Boolean>[] asked = new CompletableFuture[1];
        start(helper, 1)
                .thenExecute(guard(() -> {
                    // Une surface sans modèle ni fournisseur, dans un monde qu'un mod a créé ; une autre, à modèle, pour comparer.
                    Body own = Body.builder(rockId("bare")).radius(1000).parent(HOME)
                            .surface(Surface.builder(Surface.MAIN, world("bare")).box(new Box(-200, 0, -200, 200, 255, 200))
                                    .heights(120, 200).build()).build();
                    service.bodies().put(List.of(own, rock("bare_control", surface -> {
                    })));
                    made[0] = service.surfaces().prepare(rockId("bare_control"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> {
                    done(bare, "the creation of the bare world");
                    done(made[0], "the preparation of the control");
                }))
                // Le témoin se décharge : le repos, la surveillance et le déchargement ont eu lieu.
                .thenWaitUntil(guard(() -> check(server.getLevel(key("bare_control")) == null,
                        "the control is still loaded: " + holding("bare_control"))))
                .thenExecute(guard(() -> check(server.getLevel(key("bare")) == get(bare),
                        "the world of a surface without template nor provider was unloaded at rest")))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    check(server.getLevel(key("bare")) == get(bare), "the bare world was unloaded later");
                    asked[0] = service.surfaces().unload(rockId("bare"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(asked[0], "the explicit unload")))
                .thenExecute(guard(() -> {
                    check(get(asked[0]) && server.getLevel(key("bare")) == null, "the explicit unload was refused");
                    clean(service, "bare");
                    clean(service, "bare_control");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un engin d'AxionEngine dans le monde d'une surface le retient (déchargement demandé et repos). Sauté sans AxionEngine. */
    @GameTest(template = "empty", batch = "surfaceAxion", timeoutTicks = 2400)
    public static void anAxionCraftKeepsASurfaceWorld(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        CompletableFuture<Boolean>[] asked = new CompletableFuture[1];
        Chunks.Await await = new Chunks.Await(helper);
        Assembly[] craft = new Assembly[1];
        start(helper, 0)
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(rock("craft", surface -> {
                    })));
                    made[0] = service.surfaces().prepare(rockId("craft"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenWaitUntil(guard(() -> held(await, get(made[0]))))
                .thenExecute(guard(() -> {
                    check(state(helper, "craft").unloadable(), "an idle world is not unloadable");
                    craft[0] = AxionApi.get().assemblies().spawn(get(made[0]), BUGGY, new Vec3(8.5, 150, 8.5), new Quaternionf());
                    check(craft[0].isValid(), "no craft");
                    check(!state(helper, "craft").unloadable(), "a world with an AxionEngine craft is unloadable");
                    asked[0] = service.surfaces().unload(rockId("craft"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(asked[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(!get(asked[0]) && server.getLevel(key("craft")) != null, "a world with a craft was unloaded");
                    craft[0].entity().discard();
                    get(made[0]).setChunkForced(0, 0, false);
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    check(state(helper, "craft").unloadable(), "the world is not free after the craft left");
                    clean(service, "craft");
                }))
                .thenIdle(3)
                .thenSucceed();
    }
}
