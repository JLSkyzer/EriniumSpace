package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.dimensions.DimensionInfo;
import fr.eriniumgroup.space.api.generation.Generated;
import fr.eriniumgroup.space.api.structures.BlueprintInfo;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureStartEvent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.generation.GalaxyCell;
import fr.eriniumgroup.space.core.generation.GalaxyGrid;
import fr.eriniumgroup.space.core.generation.GenerationContext;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.SiteKey;
import fr.eriniumgroup.space.example.common.Stars;
import fr.eriniumgroup.space.example.content.ExampleContent;
import fr.eriniumgroup.space.example.server.Shuttles;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * What the example shows of the worlds of the engine, through the public API alone: a day and a weather of their own, a planet
 * that a generator makes and whose world appears on demand with a terrain of its own, a landing pad captured and placed on
 * another world, then cancelled half way.
 */
@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class WorldsGameTests {
    private static final ResourceKey<Level> MOON = Ids.level(Ids.id("moon"));
    private static final ResourceKey<Level> CINDER = Ids.level(Ids.id("cinder"));
    private static final Id BODY_ROTATION = new Id("eriniumspace", "body_rotation");
    private static final Id SEEDED_CYCLE = new Id("eriniumspace", "seeded_cycle");

    private WorldsGameTests() {
    }

    private static Runnable guard(Runnable step) {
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

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }

    private static <T> T get(CompletableFuture<T> future) {
        check(future.isDone(), "the request is not done");
        try {
            return future.join();
        } catch (CompletionException | java.util.concurrent.CancellationException e) {
            throw new GameTestAssertException("the request failed: " + (e.getCause() == null ? e : e.getCause()));
        }
    }

    private static boolean finished(StructureJob<?> job) {
        return job.state() == StructureJob.State.DONE || job.state() == StructureJob.State.FAILED
                || job.state() == StructureJob.State.CANCELLED;
    }

    /** Luna's day follows its rotation (the data of the body declares the law), and so moves on by itself. */
    @GameTest(template = "empty", batch = "worldsClocks", timeoutTicks = 600)
    public static void theMoonHasItsOwnDay(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        SpaceService space = Trips.space(helper);
        long[] first = new long[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> check(space.dimensions().info(MOON).flatMap(DimensionInfo::clock)
                        .equals(Optional.of(BODY_ROTATION)), "the day of Luna is " + space.dimensions().info(MOON))))
                .thenExecute(guard(() -> first[0] = server.getLevel(MOON).getDayTime()))
                .thenIdle(120)
                .thenExecute(guard(() -> {
                    check(server.getLevel(MOON).getDayTime() != first[0], "the day of Luna did not move: " + first[0]);
                    check(space.dimensions().info(Level.OVERWORLD).flatMap(DimensionInfo::clock).isEmpty(),
                            "the Overworld has a clock");
                }))
                .thenSucceed();
    }

    /** Cinder's weather follows a law of its own; the Overworld's does not. */
    @GameTest(template = "empty", batch = "worldsClocks", timeoutTicks = 600)
    public static void cinderHasItsOwnWeather(GameTestHelper helper) {
        SpaceService space = Trips.space(helper);
        helper.startSequence()
                .thenWaitUntil(guard(() -> check(space.dimensions().info(CINDER).flatMap(DimensionInfo::weather)
                        .equals(Optional.of(SEEDED_CYCLE)), "the weather of Cinder is " + space.dimensions().info(CINDER))))
                .thenExecute(guard(() -> check(space.dimensions().info(Level.OVERWORLD).flatMap(DimensionInfo::weather)
                        .isEmpty(), "the Overworld has a weather law")))
                .thenSucceed();
    }

    private static int[] relief(ServerLevel level) {
        List<Integer> heights = new ArrayList<>();
        for (int x = -64; x <= 64; x += 32) {
            for (int z = -64; z <= 64; z += 32) {
                // getHeight rend le bas du monde pour un chunk qui n'est pas chargé : on le charge d'abord (génération sur place).
                level.getChunk(x >> 4, z >> 4);
                heights.add(level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
            }
        }
        return heights.stream().mapToInt(Integer::intValue).toArray();
    }

    /** A planet the generator makes names the template of Luna: its world is made on demand, with a terrain of its own. */
    @GameTest(template = "empty", batch = "worldsPlanet", timeoutTicks = 1200)
    public static void aGeneratedPlanetGetsATerrainOfItsOwn(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        SpaceService space = Trips.space(helper);
        GenerationContext context = GenerationContext.of(EriniumSpaceExample.ID, 20_261_227L, new GalaxyGrid(10),
                new GalaxyCell(777_001, 5, 3));
        List<Generated> made = new Stars().generate(context);
        check(!made.isEmpty() && made.get(0).bodies().size() >= 2, "the generator made " + made);
        Body planet = made.get(0).bodies().stream().filter(body -> !body.surfaces().isEmpty()).findFirst().orElseThrow();
        Surface surface = planet.surfaces().get(0);
        check(surface.template().equals(Optional.of(Stars.TEMPLATE)), "the surface does not name the template");
        ResourceKey<Level> key = Ids.level(surface.dimension());
        CompletableFuture<ServerLevel>[] prepared = new CompletableFuture[1];
        int[][] reliefs = new int[2][];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    check(server.getLevel(key) == null, "the world exists before it is asked for");
                    space.bodies().putSystems(made.stream().map(Generated::system).toList());
                    space.bodies().put(made.get(0).bodies());
                    check(space.surfaces().state(planet.id(), surface.id()).lifecycle()
                            == fr.eriniumgroup.space.api.surfaces.SurfaceLifecycle.GENERABLE, "the planet is not generable");
                    prepared[0] = space.surfaces().prepare(planet.id(), surface.id());
                }))
                .thenWaitUntil(guard(() -> check(prepared[0].isDone(), "the world is not made yet")))
                .thenExecute(guard(() -> {
                    ServerLevel world = get(prepared[0]);
                    reliefs[0] = relief(world);
                    reliefs[1] = relief(server.getLevel(MOON));
                    check(!java.util.Arrays.equals(reliefs[0], reliefs[1]), "the planet has the relief of Luna: "
                            + java.util.Arrays.toString(reliefs[0]));
                    check(space.dimensions().info(key).map(DimensionInfo::seed).orElse(0L)
                            != space.dimensions().info(MOON).map(DimensionInfo::seed).orElse(0L),
                            "the planet has the seed of Luna");
                    space.dimensions().remove(key);
                    made.get(0).bodies().forEach(body -> space.bodies().remove(body.id(), RemovalPolicy.REATTACH_TO_PARENT));
                    space.bodies().removeSystem(made.get(0).system().id());
                }))
                .thenIdle(5)
                .thenSucceed();
    }

    private static List<BlockPos> padPlaces(BlockPos at) {
        List<BlockPos> places = new ArrayList<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                places.add(at.offset(x, 0, z));
            }
        }
        places.add(at.offset(1, 1, 1));
        return places;
    }

    /** A landing pad is captured, placed on Luna at a pace, and the same pad cancelled half way leaves nothing behind. */
    @GameTest(template = "empty", batch = "worldsPad", timeoutTicks = 1200)
    public static void theLandingPadCanBeCapturedAndPlacedOnAnotherWorld(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        SpaceService space = Trips.space(helper);
        ServerLevel level = helper.getLevel();
        ServerLevel moon = server.getLevel(MOON);
        BlockPos source = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos to = new BlockPos(1000, 200, 1000);
        BlockPos cancelled = new BlockPos(1100, 200, 1100);
        Id plan = new Id(EriniumSpaceExample.ID, "test/pad_" + UUID.randomUUID().toString().substring(0, 8));
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<?>[] placed = new StructureJob[2];
        Chunks.Await awaiting = new Chunks.Await(helper);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    // Une pose veut ses chunks chargés à la demande : on les tient (chunks « forcés » de Minecraft) le temps de l'essai.
                    for (BlockPos at : List.of(to, cancelled)) {
                        moon.setChunkForced(at.getX() >> 4, at.getZ() >> 4, true);
                    }
                })).thenWaitUntil(guard(() -> awaiting.until(moon, List.of(to, cancelled))))
                .thenExecute(guard(() -> {
                    for (BlockPos place : padPlaces(source)) {
                        level.setBlock(place, Blocks.SMOOTH_STONE.defaultBlockState(), 2);
                    }
                    level.setBlock(source.offset(1, 1, 1), ExampleContent.LAUNCH_PAD.get().defaultBlockState(), 2);
                    captured[0] = space.structures().capture(plan, Ids.of(level.dimension())).box(Box.between(
                            source.getX(), source.getY(), source.getZ(), source.getX() + 2, source.getY() + 1,
                            source.getZ() + 2)).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    check(finished(captured[0]), "the capture is " + captured[0].state());
                    check(captured[0].state() == StructureJob.State.DONE, "the capture ended " + captured[0].state() + ": "
                            + captured[0].failure());
                }))
                .thenExecute(guard(() -> {
                    placed[0] = space.structures().place(plan).at(Ids.id("moon"), to).pace(60).submit();
                    placed[1] = space.structures().place(plan).at(Ids.id("moon"), cancelled).pace(3).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    check(finished(placed[0]), "the placement is " + placed[0].state() + " at " + placed[0].progress());
                    check(placed[0].state() == StructureJob.State.DONE, "the placement ended " + placed[0].state() + ": "
                            + placed[0].failure());
                }))
                .thenExecute(guard(() -> {
                    List<BlockPos> from = padPlaces(source);
                    List<BlockPos> onto = padPlaces(to);
                    for (int i = 0; i < from.size(); i++) {
                        BlockState want = level.getBlockState(from.get(i));
                        check(moon.getBlockState(onto.get(i)).equals(want), "at " + onto.get(i) + " Luna has "
                                + moon.getBlockState(onto.get(i)) + " and the pad " + want);
                    }
                    check(!finished(placed[1]), "the slow placement is already " + placed[1].state());
                    placed[1].cancel();
                }))
                .thenWaitUntil(guard(() -> check(finished(placed[1]), "the cancelled placement is " + placed[1].state())))
                .thenExecute(guard(() -> {
                    check(placed[1].state() == StructureJob.State.CANCELLED, "the slow placement ended " + placed[1].state());
                    for (BlockPos place : padPlaces(cancelled)) {
                        check(moon.getBlockState(place).isAir(), "the cancelled placement left " + moon.getBlockState(place)
                                + " at " + place);
                    }
                    space.structures().delete(plan);
                    for (BlockPos at : List.of(to, cancelled)) {
                        moon.setChunkForced(at.getX() >> 4, at.getZ() >> 4, false);
                    }
                }))
                .thenSucceed();
    }

    private static boolean onASite(SpaceService space, ServerPlayer player) {
        return space.regions().allAt((ServerLevel) player.level(), player.blockPosition()).stream()
                .anyMatch(region -> region.type().equals(Ids.SITE));
    }

    /**
     * The asteroid of a first visit is built by the structure service of the engine: a plan the example builds in code, the
     * engine registers and places over several ticks, and the player is let out onto the pad when it is done, not before.
     */
    @GameTest(template = "empty", batch = "worldsAsteroid", timeoutTicks = 1500)
    public static void theAsteroidIsBuiltByTheStructureService(GameTestHelper helper) {
        SpaceService space = Trips.space(helper);
        Body sun = space.universe().body(Ids.id("sun")).orElseThrow();
        AsteroidField belt = AsteroidField.of(sun).orElseThrow();
        ServerPlayer player = TestPlayers.connected(helper);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, ExampleContent.LAUNCH_PAD.get().defaultBlockState());
        Shuttles.padUsed(player, helper.getLevel(), home, false);
        // The world of the tests survives from one pass to the next: an asteroid nobody has visited yet.
        String name = IntStream.range(0, belt.count()).mapToObj(i -> SiteKey.asteroid(sun.id(), i))
                .filter(rock -> space.regions().all().stream().noneMatch(r -> r.type().equals(Ids.SITE)
                        && r.data().getString("Place").startsWith(rock + "|")))
                .findFirst().orElseThrow();
        int index = SiteKey.index(name, sun.id()).orElseThrow();
        Destination asteroid = new Destination(Ids.PLACE,
                new SiteKey(name, sun.id(), belt.asteroid(sun.id(), index).orbit()).write());
        // Un écouteur global ne juge que ce qui touche ce lieu (les essais d'un lot tournent ensemble sur un seul bus), et se retire
        // toujours, même quand l'essai tombe.
        StartLog log = new StartLog();
        int[] tick = new int[2];
        long[] visit = new long[1];
        String[] problem = new String[1];
        Trips.leave(helper, player, asteroid);
        helper.startSequence()
                .thenWaitUntil(guard(() -> Trips.arrived(helper, player)))
                .thenExecute(guard(() -> {
                    long began = System.nanoTime();
                    Shuttles.airlockUsed(player, false);
                    // The tick of the visit: the plan built, encoded, compressed and written (fsync) on the server thread.
                    visit[0] = System.nanoTime() - began;
                    check(!onASite(space, player), "the player is already on the asteroid: it was not built by a job");
                    tick[0] = helper.getLevel().getServer().getTickCount();
                }))
                .thenWaitUntil(guard(() -> {
                    if (!onASite(space, player)) {
                        Chunks.pace(helper.getLevel().getServer());
                    }
                    check(onASite(space, player), "the player is not on the asteroid yet");
                }))
                .thenExecute(guard(() -> {
                    try {
                        tick[1] = helper.getLevel().getServer().getTickCount();
                        ServerLevel level = (ServerLevel) player.level();
                        check(level.dimension() == Ids.SPACE_LEVEL, "not in space");
                        BlockPos pad = player.blockPosition().west();
                        List<StructureStartEvent> starts = log.placing(Ids.SPACE, pad);
                        check(starts.size() == 1, "the structure service started " + starts.size() + " jobs for the asteroid");
                        StructureStartEvent start = starts.get(0);
                        check(start.job().state() == StructureJob.State.DONE, "the player arrived with the job "
                                + start.job().state());
                        check(level.getBlockState(pad).is(ExampleContent.LAUNCH_PAD.get()), "not next to the pad");
                        check(!level.getBlockState(pad.below(5)).isAir(), "no rock under the pad");
                        check(space.structures().blueprints().stream()
                                        .noneMatch(plan -> plan.id().path().startsWith("site/")),
                                "the plan of the asteroid is still registered");
                        EriniumSpaceExample.LOGGER.info("[worlds] the asteroid took {} ticks to build, {}; the tick of the visit "
                                + "(plan built, registered and written) took {} ms", tick[1] - tick[0], start.box(),
                                String.format(java.util.Locale.ROOT, "%.1f", visit[0] / 1e6));
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    log.close();
                    helper.getLevel().getServer().getPlayerList().remove(player);
                }))
                .thenExecute(guard(() -> check(problem[0] == null, problem[0])))
                .thenSucceed();
    }

    /**
     * What a surface made on demand costs, with the template of the example: the world made, unloaded, opened again, three
     * times over (the first is cold, the next ones warm). One value each, printed as {@code [mesure]} lines. The load of the machine
     * is <b>not</b> measured (the CPU reading of the JVM returned 0 % on every run, which is false): the lines say so, and the
     * machine is shared with other sessions. What the test made (the bodies, the world) is removed whatever happens.
     */
    @GameTest(template = "empty", batch = "worldsMeasure", timeoutTicks = 3000)
    public static void measureASurfaceOnDemand(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        SpaceService space = Trips.space(helper);
        GenerationContext context = GenerationContext.of(EriniumSpaceExample.ID, 20_261_227L, new GalaxyGrid(10),
                new GalaxyCell(777_002, 5, 3));
        List<Generated> made = new Stars().generate(context);
        Body planet = made.get(0).bodies().stream().filter(body -> !body.surfaces().isEmpty()).findFirst().orElseThrow();
        Surface surface = planet.surfaces().get(0);
        ResourceKey<Level> key = Ids.level(surface.dimension());
        long[] started = new long[1];
        int[] startTick = new int[1];
        CompletableFuture<?>[] pending = new CompletableFuture[1];
        List<String> lines = new ArrayList<>();
        // Ce que l'essai a fait, retiré quoi qu'il arrive (la fin normale, un échec en route, ou l'approche de la limite de temps).
        Runnable clean = () -> {
            try {
                space.dimensions().remove(key);
            } catch (RuntimeException e) {
                EriniumSpaceExample.LOGGER.warn("[mesure] cannot remove the world of the measure: {}", e.toString());
            }
            made.get(0).bodies().forEach(body -> {
                try {
                    space.bodies().remove(body.id(), RemovalPolicy.REATTACH_TO_PARENT);
                } catch (RuntimeException e) {
                    EriniumSpaceExample.LOGGER.warn("[mesure] cannot remove {}: {}", body.id(), e.toString());
                }
            });
            try {
                space.bodies().removeSystem(made.get(0).system().id());
            } catch (RuntimeException e) {
                EriniumSpaceExample.LOGGER.warn("[mesure] cannot remove the system: {}", e.toString());
            }
        };
        helper.runAfterDelay(2900, clean);
        var sequence = helper.startSequence()
                .thenExecute(guard(() -> {
                    check(server.getLevel(key) == null, "the world exists before it is asked for");
                    space.bodies().putSystems(made.stream().map(Generated::system).toList());
                    space.bodies().put(made.get(0).bodies());
                }));
        for (int cycle = 1; cycle <= 3; cycle++) {
            final int round = cycle;
            String name = round == 1 ? "1 cold" : round + " warm";
            sequence = sequence
                    .thenExecute(guard(() -> {
                        started[0] = System.nanoTime();
                        startTick[0] = server.getTickCount();
                        pending[0] = space.surfaces().prepare(planet.id(), surface.id());
                    }))
                    .thenWaitUntil(guard(() -> check(pending[0].isDone(), "the world is not made yet")))
                    .thenExecute(guard(() -> {
                        get((CompletableFuture<ServerLevel>) pending[0]);
                        check(server.getLevel(key) != null, "the world is not loaded");
                        lines.add(String.format(java.util.Locale.ROOT, "[mesure] surface %s, %s: %.1f ms, %d ticks, "
                                + "machine load not measured", round == 1 ? "created" : "opened again", name,
                                (System.nanoTime() - started[0]) / 1e6, server.getTickCount() - startTick[0]));
                        started[0] = System.nanoTime();
                        startTick[0] = server.getTickCount();
                        pending[0] = space.surfaces().unload(planet.id(), surface.id());
                    }))
                    .thenWaitUntil(guard(() -> check(pending[0].isDone(), "the world is not unloaded yet")))
                    .thenExecute(guard(() -> {
                        check(Boolean.TRUE.equals(get((CompletableFuture<Boolean>) pending[0])), "the world stays loaded");
                        check(server.getLevel(key) == null, "the world is still there");
                        lines.add(String.format(java.util.Locale.ROOT, "[mesure] surface unloaded, %s: %.1f ms, %d ticks, "
                                + "machine load not measured", name, (System.nanoTime() - started[0]) / 1e6,
                                server.getTickCount() - startTick[0]));
                    }));
        }
        sequence.thenExecute(() -> {
            lines.forEach(line -> EriniumSpaceExample.LOGGER.info(line));
            clean.run();
        }).thenIdle(5).thenSucceed();
    }
}
