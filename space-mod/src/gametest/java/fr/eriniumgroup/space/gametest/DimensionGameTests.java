package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.dimensions.DimensionInfo;
import fr.eriniumgroup.space.api.event.DimensionCreateEvent;
import fr.eriniumgroup.space.api.event.DimensionRemoveEvent;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.dimensions.DimensionRecord;
import fr.eriniumgroup.space.core.dimensions.DimensionRegistry;
import fr.eriniumgroup.space.core.dimensions.Origin;
import fr.eriniumgroup.space.core.dimensions.Phase;
import fr.eriniumgroup.space.server.SpaceServer;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Les mondes que le moteur crée en cours de partie, par le service (lot 3, tâche 4) : créer, décharger, recharger,
 * retirer, reprendre au démarrage, limites, événements. Chaque essai a ses clés de monde ; ceux qui changent un réglage
 * ou un écouteur global ont leur lot.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DimensionGameTests {
    private static final ResourceLocation SKY = new ResourceLocation(EriniumSpace.ID, "test_sky");
    private static final ResourceLocation SEED_PROBE = new ResourceLocation(EriniumSpace.ID, "seed_probe");
    private static final ResourceLocation FLIGHT = new ResourceLocation(EriniumSpace.ID, "test_flight");
    private static final DefinitionRef BUGGY = new DefinitionRef(new ResourceLocation("axion", "example/buggy"));
    private static final BlockPos GOLD = new BlockPos(8, 10, 8);
    private static final List<BlockPos> CENTRE = List.of(new BlockPos(8, 64, 8));

    private DimensionGameTests() {
    }

    // Aides

    /** Un échec qui n'est pas une assertion arrêterait tout le serveur d'essai : on le rend en échec de l'essai. */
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

    /** Le résultat d'une demande achevée ; son échec devient celui de l'essai. */
    private static <T> T get(CompletableFuture<T> future) {
        if (!future.isDone()) {
            throw new GameTestAssertException("the request is not done");
        }
        try {
            return future.join();
        } catch (CompletionException | java.util.concurrent.CancellationException e) {
            throw new GameTestAssertException("the request failed: " + (e.getCause() == null ? e : e.getCause()));
        }
    }

    private static <T> T need(Optional<T> value, String what) {
        return value.orElseThrow(() -> new GameTestAssertException("no " + what));
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static SpaceService service(GameTestHelper helper) {
        return SpaceApi.require(server(helper));
    }

    private static Id id(ResourceKey<Level> key) {
        return new Id(key.location().getNamespace(), key.location().getPath());
    }

    private static LevelStem sky(GameTestHelper helper) {
        return Worlds.stem(server(helper), SKY);
    }

    private static LevelStem terrain(GameTestHelper helper) {
        return Worlds.stem(server(helper), SEED_PROBE);
    }

    private static ResourceKey<Level> key(String name) {
        return Worlds.key("dim_" + name);
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        helper.assertTrue(condition, message);
    }

    /** Vrai tant que la demande n'est pas achevée ; sert à {@code thenWaitUntil}. */
    private static void done(GameTestHelper helper, CompletableFuture<?> future, String what) {
        helper.assertTrue(future.isDone(), what + " is not done yet");
    }

    /** Ce qu'une demande achevée en échec a levé. */
    private static Throwable failure(GameTestHelper helper, CompletableFuture<?> future) {
        check(helper, future.isDone(), "the request is not done");
        check(helper, future.isCompletedExceptionally(), "the request did not fail");
        try {
            future.join();
        } catch (CompletionException e) {
            return e.getCause();
        } catch (java.util.concurrent.CancellationException e) {
            return e;
        }
        throw new AssertionError("a failed request returned");
    }

    private static void refusedWith(GameTestHelper helper, CompletableFuture<?> future, String reason) {
        Throwable failure = failure(helper, future);
        check(helper, failure instanceof SpaceRefusedException refused && refused.reason().path().equals(reason),
                "expected a refusal \"" + reason + "\", got " + failure);
    }

    private static DimensionRecord record(ResourceKey<Level> key) {
        return need(SpaceServer.get().dimensionRecords().get(id(key)), "record " + key.location());
    }

    private static Optional<DimensionRecord> recordOrNone(ResourceKey<Level> key) {
        return SpaceServer.get().dimensionRecords().get(id(key));
    }

    private static Path folderOf(MinecraftServer server, ResourceKey<Level> key) {
        return server.storageSource.getDimensionPath(key);
    }

    private static boolean hasFiles(Path folder) {
        if (!Files.isDirectory(folder)) {
            return false;
        }
        try (Stream<Path> files = Files.walk(folder)) {
            return files.anyMatch(Files::isRegularFile);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static long createdAndLoaded(MinecraftServer server) {
        return SpaceServer.get().dimensionRecords().all().stream().filter(record -> record.origin() == Origin.CREATED
                && server.getLevel(ResourceKey.create(Registries.DIMENSION,
                        new ResourceLocation(record.key().namespace(), record.key().path()))) != null).count();
    }

    private static long createdNotRemoved(MinecraftServer server) {
        return SpaceServer.get().dimensionRecords().all().stream()
                .filter(record -> record.origin() == Origin.CREATED && record.phase() != Phase.REMOVED).count();
    }

    /** Pose un bloc d'or dans un monde créé : tient son chunk, attend qu'il tourne, pose. À appeler dans un {@code thenWaitUntil}. */
    private static void held(Chunks.Await await, ServerLevel level) {
        level.setChunkForced(0, 0, true);
        await.until(level, CENTRE);
    }

    private static void putGold(ServerLevel level) {
        level.setBlock(GOLD, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
        level.setChunkForced(0, 0, false);
    }

    private static CompoundTag time(long value) {
        CompoundTag params = new CompoundTag();
        params.putLong("time", value);
        return params;
    }

    // Créer

    /** Un monde créé n'existe qu'à la fin du tick : la demande ne fait rien dans la pile de l'appelant. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 400)
    public static void aCreatedWorldExistsOnlyAtTheEndOfTheTick(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("end_of_tick");
        CompletableFuture<ServerLevel>[] future = new CompletableFuture[1];
        int[] ticks = new int[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    ticks[0] = server.getTickCount();
                    future[0] = service.dimensions().create(key, sky(helper), 5L);
                    future[0].whenComplete((level, error) -> ticks[1] = server.getTickCount());
                    check(helper, !future[0].isDone(), "the world was created in the stack of the caller");
                    check(helper, server.getLevel(key) == null, "the world exists before the end of the tick");
                    check(helper, recordOrNone(key).isEmpty(), "a record exists before the end of the tick");
                }))
                .thenWaitUntil(guard(() -> done(helper, future[0], "the creation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(future[0]);
                    check(helper, server.getLevel(key) == level, "the world is not the server's");
                    check(helper, ticks[1] >= ticks[0], "completed at tick " + ticks[1] + " before it was asked (" + ticks[0] + ")");
                    check(helper, level.getSeed() == 5L, "getSeed() reads " + level.getSeed());
                    DimensionInfo info = need(service.dimensions().info(key), "info of " + key.location());
                    check(helper, info.origin() == DimensionInfo.Origin.CREATED && info.phase() == DimensionInfo.Phase.LOADED
                            && info.seed() == 5L, "info says " + info);
                    DimensionRecord record = record(key);
                    check(helper, record.phase() == Phase.LOADED && record.origin() == Origin.CREATED
                            && record.stem().length > 0, "the record says " + record);
                    BlockPos spawn = level.getSharedSpawnPos();
                    int sea = level.getChunkSource().getGenerator().getSeaLevel() + 1;
                    check(helper, spawn.getX() == 0 && spawn.getZ() == 0 && spawn.getY() == sea,
                            "the spawn point is " + spawn + ", expected (0, " + sea + ", 0)");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Une clé prise par un autre stem, une autre graine ou un monde de data pack est refusée ; le même stem et la même graine rouvrent. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 400)
    public static void creatingATakenKeyWithAnotherStemIsRefused(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("taken");
        ResourceKey<Level> datapack = Worlds.key("test_sky");
        CompletableFuture<ServerLevel> first = service.dimensions().create(key, sky(helper), 1L);
        CompletableFuture<ServerLevel> again = service.dimensions().create(key, sky(helper), 1L);
        CompletableFuture<ServerLevel> otherStem = service.dimensions().create(key, terrain(helper), 1L);
        CompletableFuture<ServerLevel> otherSeed = service.dimensions().create(key, sky(helper), 2L);
        CompletableFuture<ServerLevel> overDatapack = service.dimensions().create(datapack, sky(helper), 1L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, overDatapack, "the last request")))
                .thenExecute(guard(() -> {
                    check(helper, get(first) == server.getLevel(key), "the first creation is not the loaded world");
                    check(helper, get(again) == get(first), "the same stem and seed did not give the same world");
                    refusedWith(helper, otherStem, "in_use");
                    refusedWith(helper, otherSeed, "in_use");
                    refusedWith(helper, overDatapack, "in_use");
                    check(helper, get(first).getSeed() == 1L, "the refused creations changed the seed");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un monde créé du même stem avec deux graines a deux terrains. */
    @GameTest(template = "empty", batch = "dimTerrain", timeoutTicks = 1200)
    public static void sameStemTwoSeedsTwoTerrains(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> a = key("terrain_a");
        ResourceKey<Level> b = key("terrain_b");
        CompletableFuture<ServerLevel> first = service.dimensions().create(a, terrain(helper), 11L);
        CompletableFuture<ServerLevel> second = service.dimensions().create(b, terrain(helper), 12L);
        Chunks.Await awaitA = new Chunks.Await(helper);
        Chunks.Await awaitB = new Chunks.Await(helper);
        List<BlockPos> centres = List.of(new BlockPos(8, 64, 8), new BlockPos(24, 64, 8));
        String[] prints = new String[2];
        helper.startSequence()
                .thenWaitUntil(guard(() -> {
                    done(helper, first, "the first creation");
                    done(helper, second, "the second creation");
                }))
                .thenExecute(guard(() -> {
                    for (ServerLevel level : List.of(get(first), get(second))) {
                        level.setChunkForced(0, 0, true);
                        level.setChunkForced(1, 0, true);
                    }
                }))
                .thenWaitUntil(guard(() -> {
                    awaitA.until(get(first), centres);
                    awaitB.until(get(second), centres);
                }))
                .thenExecute(guard(() -> {
                    prints[0] = DimensionProbeGameTests.fingerprint(get(first));
                    prints[1] = DimensionProbeGameTests.fingerprint(get(second));
                    check(helper, get(first).getSeed() == 11L && get(second).getSeed() == 12L,
                            "the seeds read " + get(first).getSeed() + " and " + get(second).getSeed());
                    check(helper, !prints[0].equals(prints[1]), "two seeds gave the same terrain: " + prints[0]);
                    for (ServerLevel level : List.of(get(first), get(second))) {
                        level.setChunkForced(0, 0, false);
                        level.setChunkForced(1, 0, false);
                    }
                    service.dimensions().remove(a);
                    service.dimensions().remove(b);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Deux mondes de même stem et de même graine ont le même terrain. */
    @GameTest(template = "empty", batch = "dimTerrain", timeoutTicks = 1200)
    public static void sameSeedSameTerrain(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> a = key("same_a");
        ResourceKey<Level> b = key("same_b");
        CompletableFuture<ServerLevel> first = service.dimensions().create(a, terrain(helper), 13L);
        CompletableFuture<ServerLevel> second = service.dimensions().create(b, terrain(helper), 13L);
        Chunks.Await awaitA = new Chunks.Await(helper);
        Chunks.Await awaitB = new Chunks.Await(helper);
        List<BlockPos> centres = List.of(new BlockPos(8, 64, 8), new BlockPos(24, 64, 8));
        helper.startSequence()
                .thenWaitUntil(guard(() -> {
                    done(helper, first, "the first creation");
                    done(helper, second, "the second creation");
                }))
                .thenExecute(guard(() -> {
                    for (ServerLevel level : List.of(get(first), get(second))) {
                        level.setChunkForced(0, 0, true);
                        level.setChunkForced(1, 0, true);
                    }
                }))
                .thenWaitUntil(guard(() -> {
                    awaitA.until(get(first), centres);
                    awaitB.until(get(second), centres);
                }))
                .thenExecute(guard(() -> {
                    String one = DimensionProbeGameTests.fingerprint(get(first));
                    String two = DimensionProbeGameTests.fingerprint(get(second));
                    check(helper, one.equals(two), "the same seed gave two terrains: " + one + " | " + two);
                    for (ServerLevel level : List.of(get(first), get(second))) {
                        level.setChunkForced(0, 0, false);
                        level.setChunkForced(1, 0, false);
                    }
                    service.dimensions().remove(a);
                    service.dimensions().remove(b);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** L9 : un monde créé n'est pas dans le registre des stems, mais Minecraft et le moteur le voient (L58). */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 400)
    public static void aCreatedWorldIsNotInTheStemRegistry(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("not_in_registry");
        CompletableFuture<ServerLevel> future = service.dimensions().create(key, sky(helper), 3L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, future, "the creation")))
                .thenExecute(guard(() -> {
                    check(helper, server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(key.location()) == null,
                            "the created world is in the stem registry");
                    boolean listed = false;
                    for (ServerLevel level : server.getAllLevels()) {
                        listed |= level.dimension() == key;
                    }
                    check(helper, listed, "getAllLevels() does not hold the created world");
                    check(helper, service.dimensions().all().stream().anyMatch(info -> info.key() == key
                            && info.origin() == DimensionInfo.Origin.CREATED), "all() does not list the created world");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Décharger, recharger

    /** Un joueur dans le monde l'empêche de se décharger ; parti, il se décharge. L'écouteur de bordure de l'Overworld suit. */
    @GameTest(template = "empty", batch = "dimBorder", timeoutTicks = 800)
    public static void unloadRefusedWithAPlayerInside(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("player_inside");
        int before = borderListeners(server);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 4L);
        ServerPlayer[] player = new ServerPlayer[1];
        CompletableFuture<Boolean>[] refused = new CompletableFuture[1];
        CompletableFuture<Boolean>[] accepted = new CompletableFuture[1];
        int[] listeners = new int[2];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    listeners[0] = borderListeners(server);
                    player[0] = TestPlayers.connected(helper);
                    player[0].teleportTo(level, 8.5, 70, 8.5, 0, 0);
                    check(helper, player[0].level() == level, "the player is not in the created world");
                    refused[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, refused[0], "the first unload")))
                .thenExecute(guard(() -> {
                    check(helper, !get(refused[0]), "a world with a player inside was unloaded");
                    check(helper, server.getLevel(key) != null && record(key).phase() == Phase.LOADED,
                            "the refused unload changed the world or its record");
                    server.getPlayerList().remove(player[0]);
                    accepted[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, accepted[0], "the second unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(accepted[0]), "the empty world was not unloaded");
                    check(helper, server.getLevel(key) == null, "the world is still in the server's list");
                    check(helper, record(key).phase() == Phase.UNLOADED, "the record says " + record(key).phase());
                    listeners[1] = borderListeners(server);
                    check(helper, listeners[0] == before + 1 && listeners[1] == before,
                            "border listeners of the Overworld: " + before + " before, " + listeners[0] + " with the world, "
                                    + listeners[1] + " after the unload");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un monde déchargé et rechargé garde ses blocs, son point d'apparition et sa loi. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 1200)
    public static void unloadThenLoadKeepsBlocksAndData(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("reload");
        BlockPos spawn = new BlockPos(5, 70, 9);
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 6L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] loaded = new CompletableFuture[1];
        WeakReference<?>[] old = new WeakReference<?>[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenWaitUntil(guard(() -> held(first, get(created))))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    putGold(level);
                    level.serverLevelData.setSpawn(spawn, 0f);
                    service.dimensions().setClock(key, LevelLawGameTests.CLOCK, time(9_000));
                    old[0] = new WeakReference<>(level);
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "the unload was refused");
                    check(helper, server.getLevel(key) == null, "still loaded");
                    DimensionInfo info = need(service.dimensions().info(key), "info of " + key.location());
                    check(helper, info.phase() == DimensionInfo.Phase.UNLOADED && info.clock().isPresent(),
                            "info says " + info);
                    check(helper, hasFiles(folderOf(server, key)), "no file was written for the unloaded world");
                    loaded[0] = service.dimensions().load(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, loaded[0], "the load")))
                .thenExecute(guard(() -> {
                    ServerLevel level = need(get(loaded[0]), "world after the load");
                    check(helper, level != old[0].get(), "the reloaded world is the closed one");
                    check(helper, server.getLevel(key) == level && record(key).phase() == Phase.LOADED,
                            "the world or its record is not loaded");
                    check(helper, level.getSeed() == 6L, "the seed reads " + level.getSeed());
                    check(helper, level.getSharedSpawnPos().equals(spawn), "the spawn point is " + level.getSharedSpawnPos());
                    level.setChunkForced(0, 0, true);
                }))
                .thenWaitUntil(guard(() -> second.until(server.getLevel(key), CENTRE)))
                .thenExecute(guard(() -> {
                    ServerLevel level = server.getLevel(key);
                    check(helper, level.getBlockState(GOLD).is(Blocks.GOLD_BLOCK), "the block was lost: "
                            + level.getBlockState(GOLD));
                    check(helper, level.getDayTime() == 9_000, "the clock did not come back: " + level.getDayTime());
                    level.setChunkForced(0, 0, false);
                    service.dimensions().setClock(key, null, new CompoundTag());
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Les billets de {@code ForgeChunkManager} et les chunks de {@code /forceload} d'un monde créé reviennent à chaque
     * ouverture, sans que personne ne rappelle {@code reinstatePersistentChunks} : Minecraft ne le fait que pour les
     * mondes du démarrage (sonde de la tâche 1).
     */
    @GameTest(template = "empty", batch = "dimTickets", timeoutTicks = 1500)
    public static void aTicketIsReinstatedAtEveryOpening(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("tickets");
        UUID owner = UUID.randomUUID();
        List<String> validated = new CopyOnWriteArrayList<>();
        ForgeChunkManager.setForcedChunkLoadingCallback(EriniumSpace.ID, (level, tickets) ->
                validated.add(level.dimension().location() + " " + tickets.getEntityTickets().keySet().stream()
                        .filter(owner::equals).count()));
        BlockPos forceloaded = new BlockPos(24, 64, 8);
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 7L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] loaded = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    check(helper, ForgeChunkManager.forceChunk(level, EriniumSpace.ID, owner, 0, 0, true, true),
                            "forceChunk refused");
                    level.setChunkForced(1, 0, true); // ce que fait /forceload
                    validated.clear();
                }))
                .thenWaitUntil(guard(() -> first.until(get(created), List.of(CENTRE.get(0), forceloaded))))
                .thenExecute(guard(() -> unloaded[0] = service.dimensions().unload(key)))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "the unload was refused");
                    check(helper, validated.stream().noneMatch(line -> line.startsWith(key.location().toString())),
                            "the validator was called while unloading: " + validated);
                    loaded[0] = service.dimensions().load(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, loaded[0], "the load")))
                .thenExecute(guard(() -> check(helper, validated.contains(key.location() + " 1"),
                        "the validator was not called with the ticket at the reopening: " + validated)))
                .thenWaitUntil(guard(() -> second.until(server.getLevel(key), List.of(CENTRE.get(0), forceloaded))))
                .thenExecute(guard(() -> {
                    ServerLevel level = server.getLevel(key);
                    check(helper, level.isPositionEntityTicking(CENTRE.get(0)), "the Forge ticket does not hold its chunk");
                    check(helper, level.isPositionEntityTicking(forceloaded), "the /forceload chunk is not held again");
                    ForgeChunkManager.forceChunk(level, EriniumSpace.ID, owner, 0, 0, false, true);
                    level.setChunkForced(1, 0, false);
                    ForgeChunkManager.setForcedChunkLoadingCallback(EriniumSpace.ID, (world, tickets) -> {
                    });
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un engin d'AxionEngine empêche le monde de se décharger et de se retirer. Sauté sans AxionEngine. */
    @GameTest(template = "empty", batch = "dimAxion", timeoutTicks = 2400)
    public static void anAxionBodyKeepsTheWorldFromUnloading(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("axion");
        Vec3 at = new Vec3(8.5, 150, 8.5);
        List<BlockPos> centres = List.of(new BlockPos(8, 64, 8));
        Chunks.Await await = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, Worlds.stem(server, FLIGHT), 8L);
        Assembly[] craft = new Assembly[1];
        CompletableFuture<Boolean>[] refused = new CompletableFuture[1];
        CompletableFuture<Boolean>[] removal = new CompletableFuture[1];
        CompletableFuture<Boolean>[] accepted = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenWaitUntil(guard(() -> held(await, get(created))))
                .thenExecute(guard(() -> {
                    craft[0] = AxionApi.get().assemblies().spawn(get(created), BUGGY, at, new Quaternionf());
                    check(helper, craft[0].isValid(), "no craft");
                    refused[0] = service.dimensions().unload(key);
                    removal[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, removal[0], "the removal")))
                .thenExecute(guard(() -> {
                    check(helper, !get(refused[0]), "a world with an AxionEngine craft was unloaded");
                    refusedWith(helper, removal[0], "in_use");
                    check(helper, server.getLevel(key) != null && record(key).phase() == Phase.LOADED,
                            "the refused requests changed the world");
                    craft[0].entity().discard();
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> accepted[0] = service.dimensions().unload(key)))
                .thenWaitUntil(guard(() -> done(helper, accepted[0], "the unload after the craft left")))
                .thenExecute(guard(() -> {
                    check(helper, get(accepted[0]), "the world stayed loaded after its craft was gone");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Retirer

    /** Le dossier d'un monde retiré est mis de côté, jamais effacé ; la clé peut resservir, à neuf. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 1500)
    public static void removeSetsTheFolderAside(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("aside");
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 9L);
        CompletableFuture<Boolean>[] removed = new CompletableFuture[1];
        CompletableFuture<ServerLevel>[] again = new CompletableFuture[1];
        Path[] aside = new Path[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenWaitUntil(guard(() -> held(first, get(created))))
                .thenExecute(guard(() -> {
                    putGold(get(created));
                    removed[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, removed[0], "the removal")))
                .thenExecute(guard(() -> {
                    check(helper, get(removed[0]), "the removal answered false");
                    check(helper, server.getLevel(key) == null, "the removed world is still loaded");
                    DimensionRecord record = record(key);
                    check(helper, record.phase() == Phase.REMOVED && !record.aside().isEmpty(), "the record says " + record);
                    check(helper, !Files.isDirectory(folderOf(server, key)), "the folder is still where Minecraft looks");
                    aside[0] = server.getWorldPath(LevelResource.ROOT).resolve(record.aside());
                    check(helper, hasFiles(aside[0]), "nothing was kept at " + aside[0]);
                    check(helper, need(service.dimensions().info(key), "info of " + key.location()).phase() == DimensionInfo.Phase.REMOVED,
                            "info does not say removed");
                    again[0] = service.dimensions().create(key, sky(helper), 9L);
                }))
                .thenWaitUntil(guard(() -> done(helper, again[0], "the second creation")))
                .thenWaitUntil(guard(() -> held(second, get(again[0]))))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(again[0]);
                    check(helper, level.getBlockState(GOLD).isAir(), "the new world has the old block: " + level.getBlockState(GOLD));
                    check(helper, record(key).phase() == Phase.LOADED, "the record says " + record(key).phase());
                    check(helper, hasFiles(aside[0]), "the folder set aside was touched by the new world");
                    level.setChunkForced(0, 0, false);
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Une région dans le monde empêche son retrait ; la région partie, il se retire. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 600)
    public static void removeRefusedWhileARegionIsThere(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("region");
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 10L);
        CompletableFuture<Boolean>[] refused = new CompletableFuture[1];
        CompletableFuture<Boolean>[] accepted = new CompletableFuture[1];
        Region[] region = new Region[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    region[0] = service.regions().request(RegionGameTests.PLAIN).at(id(key),
                            List.of(new Box(0, 0, 0, 4, 4, 4))).create();
                    refused[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, refused[0], "the first removal")))
                .thenExecute(guard(() -> {
                    refusedWith(helper, refused[0], "in_use");
                    check(helper, server.getLevel(key) != null && record(key).phase() == Phase.LOADED,
                            "the refusal changed the world");
                    service.regions().remove(region[0].id());
                    accepted[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, accepted[0], "the second removal")))
                .thenExecute(guard(() -> {
                    check(helper, get(accepted[0]), "the removal was refused once the region was gone");
                    check(helper, record(key).phase() == Phase.REMOVED, "the record says " + record(key).phase());
                }))
                .thenSucceed();
    }

    /** Un monde de data pack ne se décharge ni ne se retire jamais ; recharger rend celui qui est là, une clé inconnue rend vide. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 400)
    public static void datapackWorldsAreNeverUnloadedNorRemoved(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> datapack = Worlds.key("test_sky");
        ResourceKey<Level> unknown = key("nobody");
        CompletableFuture<Boolean> unload = service.dimensions().unload(datapack);
        CompletableFuture<Boolean> remove = service.dimensions().remove(datapack);
        CompletableFuture<Optional<ServerLevel>> load = service.dimensions().load(datapack);
        CompletableFuture<Optional<ServerLevel>> missing = service.dimensions().load(unknown);
        CompletableFuture<Boolean> unloadMissing = service.dimensions().unload(unknown);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, unloadMissing, "the last request")))
                .thenExecute(guard(() -> {
                    check(helper, !get(unload), "a datapack world was unloaded");
                    check(helper, !get(remove), "a datapack world was removed");
                    check(helper, need(get(load), "world for a datapack key") == server.getLevel(datapack), "load did not rend the loaded world");
                    check(helper, get(missing).isEmpty(), "an unknown world loaded");
                    check(helper, !get(unloadMissing), "an unknown world unloaded");
                    check(helper, server.getLevel(datapack) != null, "the datapack world is gone");
                }))
                .thenSucceed();
    }

    // Reprise au démarrage

    /** Une création interrompue s'achève au démarrage ; rejouer le démarrage n'ouvre jamais un second monde. */
    @GameTest(template = "empty", batch = "dimResume", timeoutTicks = 1500)
    public static void aRecordCreatingIsResumedAtStart(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        SpaceServer space = SpaceServer.get();
        ResourceKey<Level> key = key("resume_create");
        ResourceKey<Level> fresh = key("resume_fresh");
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 14L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> unloaded[0] = service.dimensions().unload(key)))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]) && server.getLevel(key) == null, "not unloaded");
                    DimensionRecord base = record(key);
                    DimensionRegistry registry = space.dimensionRecords();
                    // Un arrêt brutal pendant la création : la phase dit « en création », le dossier est là ou non.
                    registry.put(base.withPhase(Phase.CREATING));
                    registry.put(new DimensionRecord(id(fresh), Origin.CREATED, Phase.CREATING, 15L, base.stem(), null,
                            null, new byte[0], "", base.createdAt()));
                    space.restartDimensions();
                    ServerLevel one = server.getLevel(key);
                    ServerLevel two = server.getLevel(fresh);
                    check(helper, one != null && two != null, "the interrupted creations were not finished: " + one + " " + two);
                    check(helper, one.getSeed() == 14L && two.getSeed() == 15L, "the seeds read " + one.getSeed() + " and "
                            + two.getSeed());
                    check(helper, record(key).phase() == Phase.LOADED && record(fresh).phase() == Phase.LOADED,
                            "the records say " + record(key).phase() + " and " + record(fresh).phase());
                    // Rejouer le démarrage : un seul monde par clé, le même.
                    space.restartDimensions();
                    check(helper, server.getLevel(key) == one && server.getLevel(fresh) == two, "a second world was opened");
                    long copies = 0;
                    for (ServerLevel level : server.getAllLevels()) {
                        copies += level.dimension() == key || level.dimension() == fresh ? 1 : 0;
                    }
                    check(helper, copies == 2, "worlds named by those keys: " + copies);
                    service.dimensions().remove(key);
                    service.dimensions().remove(fresh);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un retrait interrompu s'achève au démarrage, que le dossier ait été déplacé ou non. */
    @GameTest(template = "empty", batch = "dimResume", timeoutTicks = 1500)
    public static void aRecordRemovingIsResumedAtStart(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        SpaceServer space = SpaceServer.get();
        ResourceKey<Level> before = key("resume_before_move");
        ResourceKey<Level> after = key("resume_after_move");
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> a = service.dimensions().create(before, sky(helper), 16L);
        CompletableFuture<ServerLevel> b = service.dimensions().create(after, sky(helper), 17L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[2];
        helper.startSequence()
                .thenWaitUntil(guard(() -> {
                    done(helper, a, "the first creation");
                    done(helper, b, "the second creation");
                }))
                .thenWaitUntil(guard(() -> {
                    held(first, get(a));
                    held(second, get(b));
                }))
                .thenExecute(guard(() -> {
                    putGold(get(a));
                    putGold(get(b));
                    unloaded[0] = service.dimensions().unload(before);
                    unloaded[1] = service.dimensions().unload(after);
                }))
                .thenWaitUntil(guard(() -> {
                    done(helper, unloaded[0], "the first unload");
                    done(helper, unloaded[1], "the second unload");
                }))
                .thenExecute(guard(() -> {
                    check(helper, hasFiles(folderOf(server, before)) && hasFiles(folderOf(server, after)),
                            "no file to set aside");
                    DimensionRegistry registry = space.dimensionRecords();
                    // Arrêt brutal avant le déplacement : le dossier est là. Après : l'enregistrement dit REMOVING, pas le dossier.
                    registry.put(record(before).withPhase(Phase.REMOVING)
                            .withAside("eriniumspace/removed/eriniumspace/resume_before_move-test"));
                    registry.put(record(after).withPhase(Phase.REMOVING)
                            .withAside("eriniumspace/removed/eriniumspace/resume_after_move-test"));
                    try {
                        Path moved = server.getWorldPath(LevelResource.ROOT)
                                .resolve("eriniumspace/removed/eriniumspace/resume_after_move-test");
                        Files.createDirectories(moved.getParent());
                        Files.move(folderOf(server, after), moved);
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                    space.restartDimensions();
                    check(helper, record(before).phase() == Phase.REMOVED && record(after).phase() == Phase.REMOVED,
                            "the records say " + record(before).phase() + " and " + record(after).phase());
                    check(helper, !Files.isDirectory(folderOf(server, before)), "the first folder was not set aside");
                    check(helper, hasFiles(server.getWorldPath(LevelResource.ROOT)
                            .resolve("eriniumspace/removed/eriniumspace/resume_before_move-test")), "the first folder was lost");
                    check(helper, hasFiles(server.getWorldPath(LevelResource.ROOT)
                            .resolve("eriniumspace/removed/eriniumspace/resume_after_move-test")), "the second folder was lost");
                    check(helper, server.getLevel(before) == null && server.getLevel(after) == null, "a removed world is loaded");
                }))
                .thenSucceed();
    }

    // Événements, limites, lot abandonné

    /** Un écouteur annule la création, puis le retrait ; un écouteur qui lève refuse aussi. */
    @GameTest(template = "empty", batch = "dimEvents", timeoutTicks = 800)
    public static void eventsCanCancel(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("events");
        ResourceKey<Level> throwing = key("events_throwing");
        Consumer<DimensionCreateEvent> cancelCreate = event -> {
            if (event.key() == key) {
                event.setCanceled(true);
            } else if (event.key() == throwing) {
                throw new IllegalStateException("test listener that fails");
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, DimensionCreateEvent.class, cancelCreate);
        CompletableFuture<ServerLevel> cancelled = service.dimensions().create(key, sky(helper), 18L);
        CompletableFuture<ServerLevel> failed = service.dimensions().create(throwing, sky(helper), 19L);
        List<DimensionRemoveEvent> seen = new ArrayList<>();
        Consumer<DimensionRemoveEvent> cancelRemove = event -> {
            if (event.key() == key) {
                seen.add(event);
                event.setCanceled(true);
            }
        };
        CompletableFuture<ServerLevel>[] created = new CompletableFuture[1];
        CompletableFuture<Boolean>[] removal = new CompletableFuture[2];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, failed, "the second creation")))
                .thenExecute(guard(() -> {
                    refusedWith(helper, cancelled, "cancelled");
                    refusedWith(helper, failed, "cancelled");
                    check(helper, server.getLevel(key) == null && recordOrNone(key).isEmpty(),
                            "a cancelled creation left a world or a record");
                    check(helper, server.getLevel(throwing) == null && recordOrNone(throwing).isEmpty(),
                            "a creation refused by a failing listener left a world or a record");
                    MinecraftForge.EVENT_BUS.unregister(cancelCreate);
                    created[0] = service.dimensions().create(key, sky(helper), 18L);
                }))
                .thenWaitUntil(guard(() -> done(helper, created[0], "the creation without the listener")))
                .thenExecute(guard(() -> {
                    check(helper, server.getLevel(key) != null, "the creation without a listener did not happen");
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, DimensionRemoveEvent.class, cancelRemove);
                    removal[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, removal[0], "the first removal")))
                .thenExecute(guard(() -> {
                    refusedWith(helper, removal[0], "cancelled");
                    check(helper, !seen.isEmpty(), "the removal event was not published");
                    check(helper, server.getLevel(key) != null && record(key).phase() == Phase.LOADED,
                            "a cancelled removal changed the world");
                    MinecraftForge.EVENT_BUS.unregister(cancelRemove);
                    removal[1] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, removal[1], "the second removal")))
                .thenExecute(guard(() -> check(helper, get(removal[1]) && record(key).phase() == Phase.REMOVED,
                        "the removal without a listener did not happen")))
                .thenSucceed();
    }

    /** {@code dimensions.maxLoaded} borne les mondes créés chargés : au-delà, refus ; décharger rend de la place. */
    @GameTest(template = "empty", batch = "dimLimitLoaded", timeoutTicks = 800)
    public static void maxLoadedIsEnforced(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> a = key("loaded_a");
        ResourceKey<Level> b = key("loaded_b");
        Settings.hold(SpaceConfig.MAX_LOADED, (int) createdAndLoaded(server) + 1);
        CompletableFuture<ServerLevel> first = service.dimensions().create(a, sky(helper), 20L);
        CompletableFuture<ServerLevel> second = service.dimensions().create(b, sky(helper), 21L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<ServerLevel>[] third = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] reload = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, second, "the second creation")))
                .thenExecute(guard(() -> {
                    check(helper, first.isDone() && !first.isCompletedExceptionally(), "the first creation failed");
                    refusedWith(helper, second, "limit_reached");
                    check(helper, server.getLevel(b) == null && recordOrNone(b).isEmpty(),
                            "the refused creation left a world or a record");
                    unloaded[0] = service.dimensions().unload(a);
                    third[0] = service.dimensions().create(b, sky(helper), 21L);
                    reload[0] = service.dimensions().load(a);
                }))
                .thenWaitUntil(guard(() -> done(helper, reload[0], "the reload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "the unload was refused");
                    check(helper, third[0].isDone() && !third[0].isCompletedExceptionally(),
                            "the creation after the unload failed: " + (third[0].isCompletedExceptionally()
                                    ? failure(helper, third[0]) : "pending"));
                    refusedWith(helper, reload[0], "limit_reached");
                    check(helper, server.getLevel(a) == null, "the refused reload opened the world");
                    Settings.reset();
                    service.dimensions().remove(a);
                    service.dimensions().remove(b);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** {@code dimensions.maxCreated} borne les mondes créés, retirés exceptés. */
    @GameTest(template = "empty", batch = "dimLimitCreated", timeoutTicks = 800)
    public static void maxCreatedIsEnforced(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> a = key("created_a");
        ResourceKey<Level> b = key("created_b");
        Settings.hold(SpaceConfig.MAX_CREATED, (int) createdNotRemoved(server) + 1);
        CompletableFuture<ServerLevel> first = service.dimensions().create(a, sky(helper), 22L);
        CompletableFuture<ServerLevel> second = service.dimensions().create(b, sky(helper), 23L);
        CompletableFuture<Boolean>[] removed = new CompletableFuture[1];
        CompletableFuture<ServerLevel>[] third = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, second, "the second creation")))
                .thenExecute(guard(() -> {
                    check(helper, first.isDone() && !first.isCompletedExceptionally(), "the first creation failed");
                    refusedWith(helper, second, "limit_reached");
                    removed[0] = service.dimensions().remove(a);
                    third[0] = service.dimensions().create(b, sky(helper), 23L);
                }))
                .thenWaitUntil(guard(() -> done(helper, third[0], "the creation after the removal")))
                .thenExecute(guard(() -> {
                    check(helper, get(removed[0]), "the removal was refused");
                    check(helper, !third[0].isCompletedExceptionally(), "a removed world still counts: " + (third[0].isCompletedExceptionally() ? failure(helper, third[0]) : ""));
                    Settings.reset();
                    service.dimensions().remove(b);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un lot abandonné rend l'enregistrement d'un monde créé tel qu'il était. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 400)
    public static void anAbandonedBatchRestoresTheRegistry(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        SpaceServer space = SpaceServer.get();
        ResourceKey<Level> key = key("abandoned");
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 24L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    DimensionRecord before = record(key);
                    DimensionRegistry registry = space.dimensionRecords();
                    try {
                        space.simulation().store().batch(true, () -> {
                            registry.put(before.withPhase(Phase.REMOVING).withAside("abandoned"));
                            registry.put(before.withPhase(Phase.REMOVED));
                            throw new IllegalStateException("abandoned on purpose");
                        });
                        throw new AssertionError("the batch did not fail");
                    } catch (IllegalStateException expected) {
                        check(helper, expected.getMessage().equals("abandoned on purpose"), "another failure: " + expected);
                    }
                    check(helper, need(registry.get(before.key()), "record").equals(before), "the registry was not restored: "
                            + registry.get(before.key()));
                    check(helper, need(service.dimensions().info(key), "info of " + key.location()).phase() == DimensionInfo.Phase.LOADED,
                            "the service sees " + service.dimensions().info(key));
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un monde dont Minecraft refuse la construction ne laisse ni enregistrement ni monde, et la clé reste libre. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 400)
    public static void aFailedCreationLeavesNoRecord(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("failed");
        // Un type de dimension qui n'est pas déclaré : refusé à l'appel, car les clients ne le connaîtraient pas.
        LevelStem undeclared = new LevelStem(net.minecraft.core.Holder.direct(sky(helper).type().value()),
                sky(helper).generator());
        boolean refused = false;
        try {
            service.dimensions().create(key, undeclared, 25L);
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        check(helper, refused, "a stem whose dimension type is not declared was accepted");
        check(helper, server.getLevel(key) == null && recordOrNone(key).isEmpty(), "the refusal left something");
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 25L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    check(helper, server.getLevel(key) != null, "the key was not free");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Joueurs

    /** Le serveur emmène un joueur dans un monde créé ; relu à sa connexion, il y revient. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 800)
    public static void aPlayerCanBeTakenToACreatedWorld(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("visit");
        UUID who = UUID.randomUUID();
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 26L);
        ServerPlayer[] player = new ServerPlayer[2];
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    player[0] = TestPlayers.connected(helper, who);
                    player[0].setGameMode(GameType.CREATIVE);
                    player[0].teleportTo(get(created), 8.5, 70, 8.5, 90, 0);
                    check(helper, player[0].level() == get(created), "the player is not in the created world");
                    server.getPlayerList().remove(player[0]);
                    player[1] = TestPlayers.connected(helper, who);
                    check(helper, player[1].level() == get(created), "the player came back to " + player[1].level().dimension().location());
                    server.getPlayerList().remove(player[1]);
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "the world with no one left was not unloaded");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Mémoire et temps (mesures)

    /**
     * Un monde fermé qui n'a hébergé aucun engin est ramassé : la preuve que la fermeture le lâche (écouteur de bordure de
     * l'Overworld compris). Mesure le temps ; échoue s'il est encore atteignable après 20 s.
     */
    @GameTest(template = "empty", batch = "dimMemory", timeoutTicks = 1500)
    public static void aClosedWorldWithoutAnAxionBodyIsCollected(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("collected");
        Chunks.Await await = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 27L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        Object[] leak = new Object[1];
        long[] clock = new long[2];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenWaitUntil(guard(() -> held(await, get(created))))
                .thenExecute(guard(() -> {
                    putGold(get(created));
                    leak[0] = new WeakReference<>(get(created));
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "the unload was refused");
                    clock[0] = System.nanoTime();
                }))
                .thenWaitUntil(guard(() -> DimensionProbeGameTests.awaitCollected(helper, server, leak, clock)))
                .thenExecute(guard(() -> {
                    boolean leaked = clock[1] < 0;
                    EriniumSpace.LOGGER.info("dimension service: the closed world {}", leaked
                            ? "is STILL REACHABLE after 20 s of garbage collections"
                            : "was collected " + clock[1] / 1_000_000 + " ms after its unload");
                    if (leaked) {
                        EriniumSpace.LOGGER.info("dimension service: retention path {}",
                                Retention.describe(server, ((WeakReference<?>) leak[0]).get()));
                    }
                    check(helper, !leaked, "the unloaded world is still reachable");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Mesures, pas des seuils : le temps d'une création (de la demande à l'achèvement, qui attend la fin du tick), et la mémoire
     * qu'un monde chargé vide retient (tas utilisé après ramasse-miettes, avant, avec douze mondes qui tiennent un chunk
     * chacun, et une fois retirés). L'essai a son lot : rien d'autre ne tourne.
     */
    @GameTest(template = "empty", batch = "dimMeasure", timeoutTicks = 2400)
    public static void measureCreationAndMemory(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        Settings.hold(SpaceConfig.MAX_LOADED, 1000);
        Settings.hold(SpaceConfig.MAX_CREATED, 1000);
        int count = 12;
        List<ResourceKey<Level>> keys = new ArrayList<>();
        Chunks.Await[] awaits = new Chunks.Await[count];
        for (int i = 0; i < count; i++) {
            keys.add(key("measure_" + i));
            awaits[i] = new Chunks.Await(helper);
        }
        long[] heap = new long[3];
        long[] began = new long[1];
        List<CompletableFuture<ServerLevel>> futures = new ArrayList<>();
        List<CompletableFuture<Boolean>> removals = new ArrayList<>();
        double[] millis = new double[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    heap[0] = usedHeap();
                    began[0] = System.nanoTime();
                    for (int i = 0; i < count; i++) {
                        futures.add(service.dimensions().create(keys.get(i), sky(helper), 30L + i));
                    }
                }))
                .thenWaitUntil(guard(() -> futures.forEach(future -> done(helper, future, "a creation"))))
                .thenExecute(guard(() -> {
                    millis[0] = (System.nanoTime() - began[0]) / 1e6;
                    futures.forEach(future -> get(future).setChunkForced(0, 0, true));
                }))
                .thenWaitUntil(guard(() -> {
                    for (int i = 0; i < count; i++) {
                        awaits[i].until(get(futures.get(i)), CENTRE);
                    }
                }))
                .thenExecute(guard(() -> {
                    heap[1] = usedHeap();
                    futures.forEach(future -> get(future).setChunkForced(0, 0, false));
                    keys.forEach(key -> removals.add(service.dimensions().remove(key)));
                }))
                .thenWaitUntil(guard(() -> removals.forEach(removal -> done(helper, removal, "a removal"))))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    heap[2] = usedHeap();
                    EriniumSpace.LOGGER.info("dimension service: {} worlds created in {} ms from the request to the end of the "
                            + "tick ({} ms each); heap used {} MiB before, {} MiB with them loaded (one chunk held each: "
                            + "{} MiB per world), {} MiB once they are removed (one measure, not a limit)", count,
                            String.format("%.1f", millis[0]), String.format("%.1f", millis[0] / count), heap[0] >> 20,
                            heap[1] >> 20, String.format("%.1f", (heap[1] - heap[0]) / (double) count / (1 << 20)),
                            heap[2] >> 20);
                    Settings.reset();
                }))
                .thenSucceed();
    }

    private static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        for (int i = 0; i < 3; i++) {
            System.gc();
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return runtime.totalMemory() - runtime.freeMemory();
    }

    /** Les écouteurs de bordure que l'Overworld garde : un monde ouvert en ajoute un, sa fermeture doit le retirer. */
    private static int borderListeners(MinecraftServer server) {
        try {
            // La seule liste de la bordure est celle de ses écouteurs.
            Field field = null;
            for (Field each : net.minecraft.world.level.border.WorldBorder.class.getDeclaredFields()) {
                if (List.class.isAssignableFrom(each.getType())) {
                    field = each;
                }
            }
            if (field == null) {
                throw new IllegalStateException("WorldBorder has no list of listeners");
            }
            field.setAccessible(true);
            return ((List<?>) field.get(server.overworld().getWorldBorder())).size();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
