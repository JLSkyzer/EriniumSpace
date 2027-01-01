package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.SeatResult;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.dimensions.DimensionInfo;
import fr.eriniumgroup.space.api.dimensions.DimensionService;
import fr.eriniumgroup.space.api.event.DimensionCreateEvent;
import fr.eriniumgroup.space.api.event.DimensionRemoveEvent;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.dimensions.DimensionRecord;
import fr.eriniumgroup.space.core.dimensions.DimensionRegistry;
import fr.eriniumgroup.space.core.dimensions.Origin;
import fr.eriniumgroup.space.core.dimensions.Phase;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.mixin.EntitySectionManagerAccessor;
import fr.eriniumgroup.space.mixin.ServerLevelAccessor;
import fr.eriniumgroup.space.server.LevelSeeds;
import fr.eriniumgroup.space.server.SpaceServer;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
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
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.entity.ChunkEntities;
import net.minecraft.world.level.entity.EntityPersistentStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.event.level.LevelEvent;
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
    private static final String SEAT = "conducteur";
    private static final BlockPos GOLD =new BlockPos(8, 10, 8);
    private static final List<BlockPos> CENTRE = List.of(new BlockPos(8, 64, 8));

    private DimensionGameTests() {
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

    /** Le résultat d'une demande achevée ; son échec devient celui de l'essai. */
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

    static LevelStem sky(GameTestHelper helper) {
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
    static void done(GameTestHelper helper, CompletableFuture<?> future, String what) {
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

    static void refusedWith(GameTestHelper helper, CompletableFuture<?> future, String reason) {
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

    /** Une clé que l'API de Minecraft accepte et que le moteur doit refuser (ou une clé quelconque, telle quelle). */
    private static ResourceKey<Level> raw(String namespace, String path) {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation(namespace, path));
    }

    /**
     * Les enregistrements de mondes que le magasin n'a pas encore écrits sur le disque (table {@code dimensions}). Lu par
     * réflexion : le magasin ne dit pas ce qu'il garde en attente. À lire dans une suite du futur, au tick même où la demande
     * s'achève, avant que le tick suivant ne vide le magasin ; l'essai a son lot, rien d'autre n'écrit alors cette table.
     */
    @SuppressWarnings("unchecked")
    private static List<String> unwrittenRecords() {
        try {
            CachedStore store = SpaceServer.get().simulation().store();
            Field pending = CachedStore.class.getDeclaredField("pending");
            pending.setAccessible(true);
            synchronized (store) {
                return ((LinkedHashMap<Key, byte[]>) pending.get(store)).keySet().stream()
                        .filter(key -> key.table().equals("dimensions")).map(Key::id).toList();
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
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
        boolean[] inCaller = new boolean[1];
        boolean[] completedInCaller = new boolean[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    ticks[0] = server.getTickCount();
                    inCaller[0] = true;
                    future[0] = service.dimensions().create(key, sky(helper), 5L);
                    future[0].whenComplete((level, error) -> {
                        completedInCaller[0] = inCaller[0];
                        ticks[1] = server.getTickCount();
                    });
                    inCaller[0] = false;
                    check(helper, !future[0].isDone(), "the world was created in the stack of the caller");
                    check(helper, server.getLevel(key) == null, "the world exists before the end of the tick");
                    check(helper, recordOrNone(key).isEmpty(), "a record exists before the end of the tick");
                }))
                .thenWaitUntil(guard(() -> done(helper, future[0], "the creation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(future[0]);
                    check(helper, server.getLevel(key) == level, "the world is not the server's");
                    // « À la fin du tick » : l'achèvement n'est jamais dans la pile de l'appelant, et arrive au plus tard à la
                    // fin du tick de la demande (le compteur de ticks se lit au début de ce tick-là, d'où une marge de un).
                    check(helper, !completedInCaller[0], "the future completed in the stack of the caller");
                    check(helper, ticks[1] > 0 && ticks[1] - ticks[0] <= 1, "the request of tick " + ticks[0]
                            + " completed at tick " + ticks[1] + ": not at the end of the tick");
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
                    boolean kept = false;
                    try {
                        service.dimensions().setSeed(key, 7L);
                    } catch (IllegalStateException e) {
                        kept = true;
                    }
                    check(helper, kept && record(key).seed() == 6L, "the seed changed under terrain nobody gave up");
                    service.dimensions().setSeed(key, 7L, true);
                    check(helper, record(key).seed() == 7L, "the asked seed was not kept: " + record(key).seed());
                    service.dimensions().setSeed(key, 6L, true);
                    level.setChunkForced(0, 0, false);
                    service.dimensions().setClock(key, null, new CompoundTag());
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un monde déchargé change de type de dimension et garde ses blocs ; un type plus bas demande un accord. */
    @GameTest(template = "empty", batch = "dimRetype", timeoutTicks = 1200)
    public static void anUnloadedWorldTakesAnotherType(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("retype");
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 8L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] loaded = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenWaitUntil(guard(() -> held(first, get(created))))
                .thenExecute(guard(() -> {
                    putGold(get(created));
                    boolean refused = false;
                    try {
                        service.dimensions().setStem(key, typed(helper, "moon"), false);
                    } catch (IllegalArgumentException e) {
                        refused = true;
                    }
                    check(helper, refused, "a loaded world changed its type");
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "the unload was refused");
                    boolean lower = false;
                    try {
                        service.dimensions().setStem(key, typed(helper, "test_deep"), false);
                    } catch (IllegalStateException e) {
                        lower = true;
                    }
                    check(helper, lower, "a type that loses blocks was taken without a word");
                    service.dimensions().setStem(key, typed(helper, "moon"), false);
                    loaded[0] = service.dimensions().load(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, loaded[0], "the load")))
                .thenExecute(guard(() -> need(get(loaded[0]), "world after the load").setChunkForced(0, 0, true)))
                .thenWaitUntil(guard(() -> second.until(server.getLevel(key), CENTRE)))
                .thenExecute(guard(() -> {
                    ServerLevel level = server.getLevel(key);
                    check(helper, level.dimensionTypeId().location().getPath().equals("moon"),
                            "the type is " + level.dimensionTypeId().location());
                    check(helper, level.getBlockState(GOLD).is(Blocks.GOLD_BLOCK), "the block was lost: "
                            + level.getBlockState(GOLD));
                    level.setChunkForced(0, 0, false);
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Le stem d'essai avec un autre type de dimension déclaré. */
    private static LevelStem typed(GameTestHelper helper, String type) {
        return new LevelStem(server(helper).registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE,
                        new ResourceLocation("eriniumspace", type))), sky(helper).generator());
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
                    // Le validateur du moteur, que cet essai a remplacé par le sien.
                    SpaceServer.registerChunkValidation();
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
        CompletableFuture<ServerLevel>[] first = new CompletableFuture[1];
        CompletableFuture<ServerLevel>[] second = new CompletableFuture[1];
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<ServerLevel>[] third = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] reload = new CompletableFuture[1];
        // Le plafond se compte une fois les retraits en attente passés, et ne sert qu'une fois le réglage relu.
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.MAX_LOADED, (int) createdAndLoaded(server) + 1)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the setting is not written yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    first[0] = service.dimensions().create(a, sky(helper), 20L);
                    second[0] = service.dimensions().create(b, sky(helper), 21L);
                }))
                .thenWaitUntil(guard(() -> done(helper, second[0], "the second creation")))
                .thenExecute(guard(() -> {
                    check(helper, first[0].isDone() && !first[0].isCompletedExceptionally(), "the first creation failed");
                    refusedWith(helper, second[0], "limit_reached");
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
        CompletableFuture<ServerLevel>[] first = new CompletableFuture[1];
        CompletableFuture<ServerLevel>[] second = new CompletableFuture[1];
        CompletableFuture<Boolean>[] removed = new CompletableFuture[1];
        CompletableFuture<ServerLevel>[] third = new CompletableFuture[1];
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.MAX_CREATED, (int) createdNotRemoved(server) + 1)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the setting is not written yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    first[0] = service.dimensions().create(a, sky(helper), 22L);
                    second[0] = service.dimensions().create(b, sky(helper), 23L);
                }))
                .thenWaitUntil(guard(() -> done(helper, second[0], "the second creation")))
                .thenExecute(guard(() -> {
                    check(helper, first[0].isDone() && !first[0].isCompletedExceptionally(), "the first creation failed");
                    refusedWith(helper, second[0], "limit_reached");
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

    /**
     * Une création qui échoue ne laisse ni monde, ni enregistrement (sur le disque aussi), ni graine, ni écouteur de bordure,
     * et la clé reste libre. Deux échecs : un type de dimension non déclaré (refusé à l'appel), et une ouverture qui échoue
     * <b>après</b> que le monde est dans la liste de Minecraft (un écouteur de {@code LevelEvent.Load} qui lève).
     */
    @GameTest(template = "empty", batch = "dimBorderFailed", timeoutTicks = 800)
    public static void aFailedCreationLeavesNoRecord(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("failed");
        ResourceKey<Level> exploding = key("load_throws");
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
        // Une ouverture qui échoue une fois le monde ajouté : un écouteur de LevelEvent.Load lève.
        int borders = borderListeners(server);
        List<String> loads = new ArrayList<>();
        Consumer<LevelEvent.Load> explode = event -> {
            if (event.getLevel() instanceof ServerLevel level && level.dimension() == exploding) {
                loads.add(level.dimension().location().toString());
                throw new IllegalStateException("test listener of LevelEvent.Load that fails");
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Load.class, explode);
        CompletableFuture<ServerLevel> failing = service.dimensions().create(exploding, sky(helper), 28L);
        List<String>[] unwritten = new List[1];
        failing.whenComplete((level, error) -> unwritten[0] = unwrittenRecords());
        CompletableFuture<ServerLevel>[] created = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, failing, "the failing creation")))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(explode);
                    check(helper, !loads.isEmpty(), "the listener of LevelEvent.Load was never called: nothing was tried");
                    // Tous les constats ensemble : chacun a sa raison de tomber.
                    List<String> problems = new ArrayList<>();
                    Throwable failure = failing.isCompletedExceptionally() ? failure(helper, failing) : null;
                    if (!(failure instanceof IllegalStateException)) {
                        problems.add("the failure is " + failure);
                    }
                    if (server.getLevel(exploding) != null) {
                        problems.add("the world is still in the server's list");
                    }
                    for (ServerLevel level : server.getAllLevels()) {
                        if (level.dimension() == exploding) {
                            problems.add("getAllLevels() still holds the world whose opening failed");
                        }
                    }
                    if (server.forgeGetWorldMap().get(exploding) != null) {
                        problems.add("Forge's map still holds the world");
                    }
                    if (recordOrNone(exploding).isPresent()) {
                        problems.add("a record is left: " + recordOrNone(exploding));
                    }
                    if (LevelSeeds.of(exploding).isPresent()) {
                        problems.add("the seed of the world is still there");
                    }
                    if (borderListeners(server) != borders) {
                        problems.add("border listeners of the Overworld: " + borders + " before, " + borderListeners(server)
                                + " after the failed creation");
                    }
                    if (unwritten[0] == null || !unwritten[0].isEmpty()) {
                        problems.add("the undo was not written to disk when the future completed: " + unwritten[0]);
                    }
                    if (!problems.isEmpty()) {
                        // Ne rien laisser aux essais suivants.
                        service.dimensions().unload(exploding);
                        service.dimensions().remove(exploding);
                    }
                    check(helper, problems.isEmpty(), String.join("; ", problems));
                    created[0] = service.dimensions().create(exploding, sky(helper), 28L);
                }))
                .thenWaitUntil(guard(() -> done(helper, created[0], "the creation without the listener")))
                .thenExecute(guard(() -> {
                    check(helper, get(created[0]) == server.getLevel(exploding), "the key was not free");
                    service.dimensions().remove(exploding);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Une clé qui ne donne pas un dossier à elle est refusée à l'appel ; deux clés dont les dossiers s'imbriquent, par le futur. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 600)
    public static void aHostileKeyIsRefused(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        // Ces clés sortent ou se confondent sous dimensions/ : sans le refus elles seraient créées, et retirées plus bas.
        List<ResourceKey<Level>> hostile = List.of(raw(EriniumSpace.ID, "../escape_dotdot"),
                raw(EriniumSpace.ID, "a/../escape_inner"), raw(EriniumSpace.ID, "./dot_segment"),
                raw(EriniumSpace.ID, "double//slash"), raw(EriniumSpace.ID, "dotted."));
        List<String> problems = new ArrayList<>();
        List<ResourceKey<Level>> accepted = new ArrayList<>();
        for (ResourceKey<Level> key : hostile) {
            try {
                service.dimensions().create(key, sky(helper), 41L);
                accepted.add(key);
                problems.add(key.location() + " was accepted");
            } catch (IllegalArgumentException expected) {
                // c'est le refus attendu
            }
        }
        // ns:a et ns:a/b : l'un contient le dossier de l'autre, dans les deux ordres.
        ResourceKey<Level> outer = key("nest");
        ResourceKey<Level> inside = raw(EriniumSpace.ID, "dim_nest/inner");
        ResourceKey<Level> deep = raw(EriniumSpace.ID, "dim_nest_b/inner");
        ResourceKey<Level> shallow = key("nest_b");
        CompletableFuture<ServerLevel> outerFuture = service.dimensions().create(outer, sky(helper), 42L);
        CompletableFuture<ServerLevel> insideFuture = service.dimensions().create(inside, sky(helper), 43L);
        CompletableFuture<ServerLevel> deepFuture = service.dimensions().create(deep, sky(helper), 44L);
        CompletableFuture<ServerLevel> shallowFuture = service.dimensions().create(shallow, sky(helper), 45L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, shallowFuture, "the last creation")))
                .thenExecute(guard(() -> {
                    // « dim_nest » et « dim_nest_b/inner » se ressemblent par leur début, pas par leur dossier : permis.
                    boolean outerOk = outerFuture.isDone() && !outerFuture.isCompletedExceptionally();
                    boolean deepOk = deepFuture.isDone() && !deepFuture.isCompletedExceptionally();
                    Throwable insideFailure = insideFuture.isCompletedExceptionally() ? failure(helper, insideFuture) : null;
                    Throwable shallowFailure = shallowFuture.isCompletedExceptionally() ? failure(helper, shallowFuture) : null;
                    for (ResourceKey<Level> key : List.of(outer, inside, deep, shallow)) {
                        service.dimensions().remove(key);
                    }
                    for (ResourceKey<Level> key : accepted) {
                        service.dimensions().remove(key);
                    }
                    check(helper, problems.isEmpty(), String.join(", ", problems));
                    check(helper, outerOk && deepOk, "a world of its own folder was refused: " + outerFuture + " " + deepFuture);
                    check(helper, insideFailure instanceof SpaceRefusedException refusedInside
                            && refusedInside.reason().path().equals("in_use"),
                            "a world inside the folder of another was not refused (in_use): " + insideFailure);
                    check(helper, shallowFailure instanceof SpaceRefusedException refusedShallow
                            && refusedShallow.reason().path().equals("in_use"),
                            "a world whose folder holds another world's was not refused (in_use): " + shallowFailure);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un monde créé ou rouvert reçoit les réglages de réapparition de créatures du serveur (ici : difficulté paisible). */
    @GameTest(template = "empty", batch = "dimSpawn", timeoutTicks = 400)
    public static void aCreatedWorldTakesTheSpawnSettingsOfTheServer(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("spawn_settings");
        Difficulty before = server.getWorldData().getDifficulty();
        server.setDifficulty(Difficulty.PEACEFUL, true);
        boolean peaceful = !server.isSpawningMonsters();
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 46L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] reloaded = new CompletableFuture[1];
        boolean[][] flags = new boolean[2][];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    flags[0] = spawnFlags(get(created));
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> reloaded[0] = service.dimensions().load(key)))
                .thenWaitUntil(guard(() -> done(helper, reloaded[0], "the reload")))
                .thenExecute(guard(() -> {
                    flags[1] = spawnFlags(need(get(reloaded[0]), "world after the load"));
                    server.setDifficulty(before, true);
                    service.dimensions().remove(key);
                    check(helper, peaceful, "premise: the server still spawns monsters under a peaceful difficulty");
                    check(helper, !flags[0][0] && flags[0][1], "the created world spawns monsters " + flags[0][0]
                            + " and animals " + flags[0][1] + ", the server says no and yes");
                    check(helper, !flags[1][0] && flags[1][1], "the reopened world spawns monsters " + flags[1][0]
                            + " and animals " + flags[1][1] + ", the server says no and yes");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** {monstres, animaux} que le chunk source d'un monde laisse apparaître. */
    private static boolean[] spawnFlags(ServerLevel level) {
        try {
            ServerChunkCache source = level.getChunkSource();
            Field enemies = ServerChunkCache.class.getDeclaredField("spawnEnemies");
            Field friendlies = ServerChunkCache.class.getDeclaredField("spawnFriendlies");
            enemies.setAccessible(true);
            friendlies.setAccessible(true);
            return new boolean[] {enemies.getBoolean(source), friendlies.getBoolean(source)};
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Écrits avant que la demande ne s'achève : le passage à « chargé » (création, rechargement) est durable, pas en attente. */
    @GameTest(template = "empty", batch = "dimDurable", timeoutTicks = 600)
    public static void theLoadedPhaseIsWrittenBeforeTheFutureCompletes(GameTestHelper helper) {
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("durable");
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 47L);
        List<String>[] afterCreation = new List[1];
        created.whenComplete((level, error) -> afterCreation[0] = unwrittenRecords());
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] reloaded = new CompletableFuture[1];
        List<String>[] afterReload = new List[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    check(helper, afterCreation[0] != null && afterCreation[0].isEmpty(),
                            "the world was created but its record was still waiting to be written: " + afterCreation[0]);
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "the unload was refused");
                    reloaded[0] = service.dimensions().load(key);
                    reloaded[0].whenComplete((level, error) -> afterReload[0] = unwrittenRecords());
                }))
                .thenWaitUntil(guard(() -> done(helper, reloaded[0], "the reload")))
                .thenExecute(guard(() -> {
                    check(helper, afterReload[0] != null && afterReload[0].isEmpty(),
                            "the world was reloaded but its record was still waiting to be written: " + afterReload[0]);
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Appels hors du fil du serveur

    /** Les quatre appels refusent un autre fil que celui du serveur, sans rien demander. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 400)
    public static void anOffThreadCallIsRefused(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("off_thread");
        LevelStem stem = sky(helper);
        // Le service est pris ici, sur le fil du serveur (SpaceService.dimensions() refuse déjà un autre fil) : c'est la
        // référence gardée par un mod, passée à un autre fil, que le service lui-même doit refuser.
        DimensionService dimensions = service.dimensions();
        List<String> results = new CopyOnWriteArrayList<>();
        Thread caller = new Thread(() -> {
            record Call(String name, Runnable run) {
            }
            for (Call call : List.of(new Call("create", () -> dimensions.create(key, stem, 48L)),
                    new Call("load", () -> dimensions.load(key)),
                    new Call("unload", () -> dimensions.unload(key)),
                    new Call("remove", () -> dimensions.remove(key)))) {
                try {
                    call.run().run();
                    results.add(call.name() + " was accepted off the server thread");
                } catch (IllegalStateException expected) {
                    // refusé : ce qu'on attend
                } catch (RuntimeException other) {
                    results.add(call.name() + " threw " + other);
                }
            }
        }, "dimension-off-thread-test");
        helper.startSequence()
                .thenExecute(guard(() -> {
                    caller.start();
                    try {
                        caller.join(10_000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    check(helper, !caller.isAlive(), "the calling thread did not finish");
                }))
                .thenIdle(3)
                .thenExecute(guard(() -> {
                    boolean created = server.getLevel(key) != null;
                    boolean recorded = recordOrNone(key).isPresent();
                    // Un monde créé par erreur est retiré avant de juger, pour ne rien laisser aux essais suivants.
                    dimensions.remove(key);
                    check(helper, results.isEmpty(), String.join("; ", results));
                    check(helper, !created && !recorded, "an off-thread request was run anyway");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Ce qui retient un monde : passage, parcelle, engin dont on ne sait rien

    /** Un passage en cours qui part du monde ou y arrive l'empêche de se décharger et de se retirer. */
    @GameTest(template = "empty", batch = "dimTransit", timeoutTicks = 1500)
    public static void aPassageUnderWayKeepsTheWorld(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("passage");
        Chunks.Await await = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 49L);
        boolean[] stays = {true, true};
        ArmorStand[] stands = new ArmorStand[2];
        CompletableFuture<Boolean>[] unload = new CompletableFuture[2];
        CompletableFuture<Boolean>[] remove = new CompletableFuture[2];
        CompletableFuture<Boolean>[] last = new CompletableFuture[1];
        BlockPos arrival = new BlockPos(8, 70, 8);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenWaitUntil(guard(() -> held(await, get(created))))
                // Vers le monde créé : le passager part de l'Overworld.
                .thenExecute(guard(() -> {
                    BlockPos from = helper.absolutePos(new BlockPos(2, 2, 2));
                    ArmorStand stand = new ArmorStand(helper.getLevel(), from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
                    stand.setNoGravity(true);
                    helper.getLevel().addFreshEntity(stand);
                    stands[0] = stand;
                    service.transits().request(get(created), arrival).passengers(List.of(stand))
                            .validIf(entity -> stays[0]).mover(who -> {
                            }).start();
                    check(helper, service.transits().pending(stand.getUUID()), "no passage started");
                    unload[0] = service.dimensions().unload(key);
                    remove[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, remove[0], "the first removal")))
                .thenExecute(guard(() -> {
                    stays[0] = false; // le passage s'arrête de lui-même au prochain tick
                    check(helper, !get(unload[0]), "a world a passage was heading to was unloaded");
                    refusedWith(helper, remove[0], "in_use");
                    check(helper, server.getLevel(key) == get(created), "the world was closed under the passage");
                }))
                .thenWaitUntil(guard(() -> check(helper, !service.transits().pending(stands[0].getUUID()),
                        "the first passage is not over")))
                .thenExecute(guard(() -> stands[0].discard()))
                // Depuis le monde créé : le passager y est, et part vers l'Overworld.
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    ArmorStand stand = new ArmorStand(level, 8.5, 70, 8.5);
                    stand.setNoGravity(true);
                    level.addFreshEntity(stand);
                    stands[1] = stand;
                    service.transits().request(helper.getLevel(), helper.absolutePos(new BlockPos(3, 2, 3)))
                            .passengers(List.of(stand)).validIf(entity -> stays[1]).mover(who -> {
                            }).start();
                    check(helper, service.transits().pending(stand.getUUID()), "no second passage started");
                    unload[1] = service.dimensions().unload(key);
                    remove[1] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, remove[1], "the second removal")))
                .thenExecute(guard(() -> {
                    stays[1] = false;
                    boolean unloaded = get(unload[1]);
                    check(helper, !unloaded, "a world a passage was leaving was unloaded");
                    refusedWith(helper, remove[1], "in_use");
                }))
                .thenWaitUntil(guard(() -> check(helper, !service.transits().pending(stands[1].getUUID()),
                        "the second passage is not over")))
                .thenExecute(guard(() -> {
                    stands[1].discard();
                    last[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, last[0], "the unload once the passages are over")))
                .thenExecute(guard(() -> {
                    check(helper, get(last[0]), "the world stayed loaded after its passages were over");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Une parcelle rendue et pas encore vidée, dans le monde, l'empêche de se décharger et de se retirer. */
    @GameTest(template = "empty", batch = "dimErase", timeoutTicks = 3000)
    public static void aParcelBeingEmptiedKeepsTheWorld(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("erasing"); // la dimension de l'espace de parcelles « test_created »
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 50L);
        Region[] region = new Region[1];
        CompletableFuture<Boolean>[] unload = new CompletableFuture[1];
        CompletableFuture<Boolean>[] remove = new CompletableFuture[1];
        CompletableFuture<Boolean>[] poll = new CompletableFuture[1];
        int[] refusals = {0};
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    region[0] = service.regions().request(RegionGameTests.PLAIN)
                            .inSpace(new Id(EriniumSpace.ID, "test_created"), 1, 1).create();
                    check(helper, region[0].dimension().equals(id(key)), "the parcel is in " + region[0].dimension());
                    // Rendue : plus aucune région, mais la parcelle attend son effacement, qui se fait au fil des ticks.
                    service.regions().remove(region[0].id());
                    unload[0] = service.dimensions().unload(key);
                    remove[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, remove[0], "the removal")))
                .thenExecute(guard(() -> {
                    check(helper, !get(unload[0]), "a world with a parcel to empty was unloaded");
                    refusedWith(helper, remove[0], "in_use");
                    check(helper, server.getLevel(key) == get(created), "the world was closed under the erasure");
                }))
                // Le balayage ne vide qu'une parcelle à la fois, par petits morceaux : celle-ci passe après toutes celles que
                // d'autres essais ont rendues, dans le désordre. On la redemande tant que le service refuse, mais sans
                // attendre ce que ces autres essais ont laissé : ce qui compte (le refus, le monde ouvert) est jugé plus haut.
                .thenWaitUntil(guard(() -> {
                    if (poll[0] == null || poll[0].isDone() && !get(poll[0])) {
                        refusals[0] += poll[0] == null ? 0 : 1;
                        poll[0] = service.dimensions().unload(key);
                    }
                    check(helper, refusals[0] >= 300 || poll[0].isDone() && poll[0].getNow(false),
                            "the parcel is still being emptied (" + refusals[0] + " refusals)");
                }))
                .thenExecute(guard(() -> {
                    EriniumSpace.LOGGER.info("dimension service: a freed parcel kept its world loaded for {} refused "
                            + "requests; parcels waiting: {}", refusals[0], erasureReport(service));
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Le morceau, loin du point d'apparition, dont ces essais abîment les entités. */
    private static final ChunkPos FAR = new ChunkPos(40, 40);

    /** Un monde où une entité se trouve là où celles que le disque garde ne se lisent plus. */
    private static final class Unread {
        private ServerLevel level;
        private UUID stored;
        private ArmorStand present;
        private StoredChunk damaged;
        private Rescue rescue;
        private CompletableFuture<Boolean> asked;
    }

    private static GameTestSequence unread(GameTestHelper helper, ResourceKey<Level> key, Unread made) {
        CompletableFuture<ServerLevel> created = service(helper).dimensions().create(key, sky(helper), 70L);
        CompletableFuture<?>[] written = new CompletableFuture<?>[1];
        return helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    made.level = get(created);
                    made.level.setChunkForced(FAR.x, FAR.z, true);
                }))
                .thenWaitUntil(guard(() -> check(helper, made.level.areEntitiesLoaded(FAR.toLong()), "not read yet")))
                .thenExecute(guard(() -> {
                    made.stored = stand(made.level, 100).getUUID();
                    made.level.setChunkForced(FAR.x, FAR.z, false);
                }))
                .thenWaitUntil(guard(() -> check(helper, StoredChunk.gone(made.level, FAR), "still loaded")))
                .thenExecute(guard(() -> written[0] = StoredChunk.written(made.level)))
                .thenWaitUntil(guard(() -> done(helper, written[0], "the writing")))
                .thenExecute(guard(() -> {
                    made.damaged = StoredChunk.damage(made.level, StoredChunk.ENTITIES, FAR);
                    made.level.setChunkForced(FAR.x, FAR.z, true);
                }))
                .thenWaitUntil(guard(() -> check(helper, Chunks.loaded(made.level, FAR), "not loaded again")))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    check(helper, !made.level.areEntitiesLoaded(FAR.toLong()), "the damaged entities were read");
                    made.present = stand(made.level, 110);
                    made.rescue = new Rescue(made.level, FAR);
                }));
    }

    private static ArmorStand stand(ServerLevel level, int y) {
        ArmorStand stand = new ArmorStand(level, FAR.getMiddleBlockX() + 0.5, y, FAR.getMiddleBlockZ() + 0.5);
        stand.setNoGravity(true);
        level.addFreshEntity(stand);
        return stand;
    }

    /**
     * Minecraft n'écrit jamais un morceau dont les entités du disque ne se lisent pas, et sa sauvegarde complète l'attend sans
     * fin dès qu'une entité y est en mémoire. Le monde reste donc ouvert, l'entité avec lui ; le fichier remis, il se ferme et
     * revient avec les deux.
     */
    @GameTest(template = "empty", batch = "dimUnread", timeoutTicks = 12_000)
    public static void aWorldWithAnEntityMinecraftCannotWriteStaysOpen(GameTestHelper helper) {
        ResourceKey<Level> key = key("unread");
        DimensionService dimensions = service(helper).dimensions();
        Unread made = new Unread();
        Logs logs = new Logs();
        CompletableFuture<Optional<ServerLevel>>[] reopened = new CompletableFuture[1];
        unread(helper, key, made)
                .thenExecute(guard(() -> made.asked = dimensions.unload(key)))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the unloading")))
                .thenExecute(guard(() -> {
                    check(helper, !made.rescue.needed(), "the server was stuck in the saving of the world for "
                            + Rescue.SECONDS + " s, and would have stayed there");
                    check(helper, !get(made.asked) && server(helper).getLevel(key) == made.level && !made.present.isRemoved(),
                            "the world was closed over an entity it could not write");
                    int said = logs.said(key.location() + " stays loaded");
                    check(helper, said == 1 && logs.said(made.present.getUUID().toString()) == 1, "the log said it " + said
                            + " time(s)");
                    made.damaged.restore();
                    made.asked = dimensions.unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the second unloading")))
                .thenExecute(guard(() -> {
                    check(helper, !made.rescue.needed(), "the server was stuck in the saving of the world");
                    check(helper, get(made.asked), "still open once the file was put back");
                    made.rescue.close();
                    logs.close();
                    reopened[0] = dimensions.load(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, reopened[0], "the opening")))
                .thenExecute(guard(() -> made.level = need(get(reopened[0]), "world")))
                .thenWaitUntil(guard(() -> check(helper, made.level.areEntitiesLoaded(FAR.toLong()), "not read back")))
                .thenExecute(guard(() -> {
                    check(helper, made.level.getEntity(made.stored) != null, "the entity of the file is lost");
                    check(helper, made.level.getEntity(made.present.getUUID()) != null, "the entity that was there is lost");
                    made.asked = dimensions.remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the removal")))
                .thenSucceed();
    }

    /**
     * Une entité que le monde est encore en train de lire, et qui se trouve dans le morceau d'à côté, lui illisible (le passager
     * d'un bateau au bord du sien) : elle aurait figé la fermeture, une fois lue.
     */
    @GameTest(template = "empty", batch = "dimUnreadComing", timeoutTicks = 12_000)
    public static void anEntityStillBeingReadIsSeenBeforeTheWorldCloses(GameTestHelper helper) {
        ResourceKey<Level> key = key("unread_coming");
        DimensionService dimensions = service(helper).dimensions();
        CompletableFuture<ServerLevel> created = dimensions.create(key, sky(helper), 72L);
        // Deux morceaux voisins, chacun dans son fichier.
        ChunkPos home = new ChunkPos(1023, 1000);
        ChunkPos unreadable = new ChunkPos(1024, 1000);
        Unread made = new Unread();
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    made.level = get(created);
                    // Un morceau lu : sans lui, la sauvegarde n'aurait rien à écrire et ne prendrait pas ce qui arrive.
                    made.level.setChunkForced(FAR.x, FAR.z, true);
                }))
                .thenWaitUntil(guard(() -> check(helper, made.level.areEntitiesLoaded(FAR.toLong()), "not read yet")))
                .thenExecute(guard(() -> {
                    StoredChunk.scribble(made.level, unreadable);
                    made.present = new ArmorStand(made.level, unreadable.getMinBlockX() + 0.5, 100, unreadable.getMinBlockZ() + 0.5);
                    made.stored = made.present.getUUID();
                    PersistentEntitySectionManager<Entity> entities = ((ServerLevelAccessor) made.level).eriniumspace$entities();
                    write(entities, home, made.present);
                    made.rescue = new Rescue(made.level, unreadable);
                    // Les deux s'ouvrent, et le monde se ferme à la fin de ce tic, avant d'avoir pris ce qu'il y lit.
                    entities.updateChunkStatus(unreadable, FullChunkStatus.FULL);
                    entities.updateChunkStatus(home, FullChunkStatus.FULL);
                    made.asked = dimensions.unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the unloading")))
                .thenExecute(guard(() -> {
                    check(helper, !made.rescue.needed(), "the server was stuck in the saving of the world for "
                            + Rescue.SECONDS + " s, and would have stayed there");
                    check(helper, !get(made.asked) && server(helper).getLevel(key) == made.level
                            && made.level.getEntity(made.stored) != null, "the world was closed over an entity it could not write");
                    made.level.getEntity(made.stored).discard();
                    made.asked = dimensions.remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the removal")))
                .thenExecute(guard(() -> {
                    check(helper, get(made.asked), "the world is still there");
                    made.rescue.close();
                }))
                .thenSucceed();
    }

    /** Écrit cette entité dans le fichier de ce morceau, où qu'elle se trouve. */
    @SuppressWarnings("unchecked")
    private static void write(PersistentEntitySectionManager<Entity> entities, ChunkPos at, Entity entity) {
        ((EntityPersistentStorage<Entity>) ((EntitySectionManagerAccessor) entities).eriniumspace$storage())
                .storeEntities(new ChunkEntities<>(at, List.of(entity)));
    }

    /** Un monde qu'on retire part même ainsi : le journal dit qui manque à son dossier, où le fichier abîmé reste tel quel. */
    @GameTest(template = "empty", batch = "dimUnreadRemoved", timeoutTicks = 12_000)
    public static void aWorldWithAnEntityMinecraftCannotWriteIsRemoved(GameTestHelper helper) {
        ResourceKey<Level> key = key("unread_removed");
        MinecraftServer server = server(helper);
        Unread made = new Unread();
        Logs logs = new Logs();
        unread(helper, key, made)
                .thenExecute(guard(() -> made.asked = service(helper).dimensions().remove(key)))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the removal")))
                .thenExecute(guard(() -> {
                    check(helper, !made.rescue.needed(), "the server was stuck in the saving of the world for "
                            + Rescue.SECONDS + " s, and would have stayed there");
                    check(helper, get(made.asked) && server.getLevel(key) == null, "the world is still there");
                    made.rescue.close();
                    check(helper, logs.said(made.present.getUUID().toString()) == 1, "the log does not say who was left out");
                    logs.close();
                    Path removed = server.getWorldPath(LevelResource.ROOT).resolve(record(key).aside());
                    check(helper, made.damaged.stillDamaged(removed.resolve(folderOf(server, key).relativize(made.damaged.file()))),
                            "the damaged file was written over");
                }))
                .thenSucceed();
    }

    /** Où en sont les parcelles rendues du service de régions : de quoi lire un blocage dans le message d'un essai. */
    static String erasureReport(SpaceService service) {
        try {
            java.lang.reflect.Method method = service.regions().getClass().getDeclaredMethod("erasureReport");
            method.setAccessible(true);
            return (String) method.invoke(service.regions());
        } catch (ReflectiveOperationException e) {
            return "(no report: " + e + ")";
        }
    }

    /** Un AxionEngine qui ne sait pas énumérer ses engins ne laisse décharger ni retirer aucun monde (dans le doute, il reste). */
    @GameTest(template = "empty", batch = "dimAxion", timeoutTicks = 800)
    public static void anUnknownCraftListingKeepsTheWorld(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("unknown_craft");
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 51L);
        Runnable[] restore = new Runnable[1];
        CompletableFuture<Boolean>[] unload = new CompletableFuture[2];
        CompletableFuture<Boolean>[] remove = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    restore[0] = AxionBridge.listingForTests(level -> {
                        throw new UnsupportedOperationException("test: this AxionEngine lists nothing");
                    });
                    unload[0] = service.dimensions().unload(key);
                    remove[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, remove[0], "the removal")))
                .thenExecute(guard(() -> {
                    restore[0].run();
                    boolean unloaded = get(unload[0]);
                    boolean stillThere = server.getLevel(key) == get(created) && record(key).phase() == Phase.LOADED;
                    Throwable failure = remove[0].isCompletedExceptionally() ? failure(helper, remove[0]) : null;
                    check(helper, !unloaded, "a world was unloaded although AxionEngine cannot list its craft");
                    check(helper, failure instanceof SpaceRefusedException refused && refused.reason().path().equals("in_use"),
                            "the removal was not refused (in_use): " + failure);
                    check(helper, stillThere, "the world or its record changed");
                    unload[1] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unload[1], "the unload once AxionEngine lists again")))
                .thenExecute(guard(() -> {
                    check(helper, get(unload[1]), "the world stayed loaded once the listing worked again");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Fermeture, retrait repris

    /**
     * Un écouteur de {@code LevelEvent.Unload} qui lève n'empêche pas la fermeture du monde : ses fichiers ne restent pas
     * tenus ouverts (le retrait qui suit peut mettre le dossier de côté), et l'erreur de l'écouteur arrive par le futur.
     */
    @GameTest(template = "empty", batch = "dimBorderUnload", timeoutTicks = 1500)
    public static void anUnloadListenerThatThrowsStillClosesTheWorld(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("unload_throws");
        int borders = borderListeners(server);
        Chunks.Await await = new Chunks.Await(helper);
        List<String> unloads = new ArrayList<>();
        Consumer<LevelEvent.Unload> explode = event -> {
            if (event.getLevel() instanceof ServerLevel level && level.dimension() == key) {
                unloads.add(level.dimension().location().toString());
                throw new IllegalStateException("test listener of LevelEvent.Unload that fails");
            }
        };
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 52L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<Boolean>[] removed = new CompletableFuture[1];
        ServerLevel[] world = new ServerLevel[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenWaitUntil(guard(() -> held(await, get(created))))
                .thenExecute(guard(() -> {
                    world[0] = get(created);
                    check(helper, !chunkStorageClosed(world[0]), "the files of the world are closed before the unload");
                    putGold(world[0]); // des fichiers de région à fermer
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Unload.class, explode);
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(explode);
                    check(helper, !unloads.isEmpty(), "the Unload listener was never called: nothing was tried");
                    Throwable failure = failure(helper, unloaded[0]);
                    check(helper, failure instanceof IllegalStateException
                            && String.valueOf(failure.getMessage()).contains("LevelEvent.Unload"),
                            "the error of the listener did not come back: " + failure);
                    boolean closed = chunkStorageClosed(world[0]);
                    check(helper, server.getLevel(key) == null, "the world is still in the server's list");
                    check(helper, borderListeners(server) == borders, "border listeners of the Overworld: " + borders
                            + " before, " + borderListeners(server) + " after");
                    check(helper, LevelSeeds.of(key).isEmpty(), "the seed of the closed world is still there");
                    Phase phase = record(key).phase();
                    removed[0] = service.dimensions().remove(key);
                    check(helper, phase == Phase.UNLOADED, "the world is closed, but its record says " + phase);
                    check(helper, closed, "the files of the world were not closed: the listener's error skipped level.close()");
                }))
                .thenWaitUntil(guard(() -> done(helper, removed[0], "the removal")))
                .thenExecute(guard(() -> {
                    check(helper, get(removed[0]), "the removal answered false");
                    check(helper, record(key).phase() == Phase.REMOVED, "the record says " + record(key).phase());
                    check(helper, !Files.isDirectory(folderOf(server, key)), "the folder could not be set aside");
                }))
                .thenSucceed();
    }

    /** La même au retrait : il s'achève, et l'erreur de l'écouteur arrive par le futur. */
    @GameTest(template = "empty", batch = "dimRemoveThrows", timeoutTicks = 1500)
    public static void anUnloadListenerThatThrowsDoesNotLeaveARemovalUnfinished(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("remove_throws");
        Consumer<LevelEvent.Unload> explode = event -> {
            if (event.getLevel() instanceof ServerLevel level && level.dimension() == key) {
                throw new IllegalStateException("test listener of LevelEvent.Unload that fails");
            }
        };
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 54L);
        CompletableFuture<Boolean>[] removed = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    get(created);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Unload.class, explode);
                    removed[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, removed[0], "the removal")))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(explode);
                    Throwable failure = failure(helper, removed[0]);
                    Phase phase = record(key).phase();
                    // Rien à faire de plus s'il est retiré.
                    service.dimensions().remove(key);
                    check(helper, String.valueOf(failure.getMessage()).contains("LevelEvent.Unload"),
                            "the error of the listener did not come back: " + failure);
                    check(helper, server.getLevel(key) == null, "the world is still in the server's list");
                    check(helper, phase == Phase.REMOVED, "the world is closed, but its record says " + phase);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Vrai si le travailleur d'entrées-sorties des chunks du monde est fermé : {@code ServerLevel.close()} est passé par là. */
    private static boolean chunkStorageClosed(ServerLevel level) {
        try {
            Field worker = net.minecraft.world.level.chunk.storage.ChunkStorage.class.getDeclaredField("worker");
            worker.setAccessible(true);
            Object io = worker.get(level.getChunkSource().chunkMap);
            Field shutdown = net.minecraft.world.level.chunk.storage.IOWorker.class.getDeclaredField("shutdownRequested");
            shutdown.setAccessible(true);
            return ((java.util.concurrent.atomic.AtomicBoolean) shutdown.get(io)).get();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Un retrait repris après un échec, monde resté ouvert, refait les vérifications : un joueur y est venu. */
    @GameTest(template = "empty", batch = "dimLife", timeoutTicks = 800)
    public static void aResumedRemovalChecksAnOpenWorldAgain(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        SpaceServer space = SpaceServer.get();
        ResourceKey<Level> key = key("resumed_open");
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 53L);
        ServerPlayer[] player = new ServerPlayer[1];
        CompletableFuture<Boolean>[] first = new CompletableFuture[1];
        CompletableFuture<Boolean>[] second = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    // L'échec d'une sauvegarde ou d'un déplacement laisse « en retrait » un monde resté ouvert ; un joueur y arrive.
                    space.dimensionRecords().put(record(key).withPhase(Phase.REMOVING)
                            .withAside("eriniumspace/removed/eriniumspace/resumed_open-test"));
                    player[0] = TestPlayers.connected(helper);
                    player[0].teleportTo(get(created), 8.5, 70, 8.5, 0, 0);
                    check(helper, player[0].level() == get(created), "the player is not in the world");
                    first[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, first[0], "the first removal")))
                .thenExecute(guard(() -> {
                    ServerLevel level = server.getLevel(key);
                    Phase phase = record(key).phase();
                    Throwable failure = first[0].isCompletedExceptionally() ? failure(helper, first[0]) : null;
                    server.getPlayerList().remove(player[0]);
                    check(helper, failure instanceof SpaceRefusedException refused && refused.reason().path().equals("in_use"),
                            "the resumed removal was not refused (in_use): " + failure);
                    check(helper, level == get(created) && phase == Phase.REMOVING,
                            "the refused removal changed the world (" + level + ") or its phase (" + phase + ")");
                    second[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, second[0], "the second removal")))
                .thenExecute(guard(() -> {
                    check(helper, get(second[0]), "the removal was refused once the player was gone");
                    check(helper, record(key).phase() == Phase.REMOVED && server.getLevel(key) == null,
                            "the record says " + record(key).phase());
                }))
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
     * Demande D8 à AxionEngine, livrée le 25/12 : un monde fermé avec un engin dedans, qui a volé conducteur assis, est
     * ramassé comme un monde vide, puis rouvert avec son engin. Fermé comme à l'arrêt du serveur (sauvegarde,
     * {@code LevelEvent.Unload}, fermeture), sans que l'engin ait quitté le monde avant. Mesure le temps ; échoue si le monde
     * est encore atteignable après 20 s. Sauté sans AxionEngine.
     */
    @GameTest(template = "empty", batch = "dimAxionMemory", timeoutTicks = 2400)
    public static void aWorldClosedWithACraftInsideIsCollectedAndReopensWithIt(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        MinecraftServer server = server(helper);
        ResourceKey<Level> key = key("craft_inside");
        Vec3 at = new Vec3(8.5, 150, 8.5);
        List<BlockPos> centres = flightCentres();
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        Assembly[] craft = new Assembly[1];
        ServerPlayer[] player = new ServerPlayer[1];
        double[] xs = new double[2];
        UUID[] id = new UUID[1];
        Object[] leak = new Object[1];
        long[] clock = new long[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    ServerLevel level = Worlds.create(server, key, FLIGHT, 31L);
                    centres.forEach(pos -> level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true));
                }))
                .thenWaitUntil(guard(() -> first.until(server.getLevel(key), centres)))
                .thenExecute(guard(() -> {
                    ServerLevel level = server.getLevel(key);
                    player[0] = TestPlayers.connected(helper);
                    player[0].setGameMode(GameType.CREATIVE);
                    player[0].getAbilities().flying = true;
                    player[0].teleportTo(level, at.x, at.y, at.z + 6, 0, 0);
                    craft[0] = AxionApi.get().assemblies().spawn(level, BUGGY, at, new Quaternionf());
                    id[0] = craft[0].id();
                }))
                .thenWaitUntil(guard(() -> check(helper, craft[0].isValid() && !craft[0].seats().isEmpty()
                        && craft[0].massProperties().isPresent(), "the craft is not simulated yet")))
                .thenExecute(guard(() -> {
                    SeatResult result = craft[0].seat(SEAT, player[0]);
                    check(helper, result.status() == SeatResult.Status.SEATED, "not seated: " + result.status());
                    xs[0] = craft[0].transform().position().x;
                }))
                .thenExecuteFor(40, () -> craft[0].setLinearVelocity(new Vec3(10, 0, 0)))
                .thenExecute(guard(() -> {
                    xs[1] = craft[0].transform().position().x;
                    check(helper, xs[1] - xs[0] > 15, "the craft barely moved: " + (xs[1] - xs[0]) + " blocks");
                    server.getPlayerList().remove(player[0]);
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    ServerLevel level = server.getLevel(key);
                    check(helper, craft[0].entity().level() == level, "the craft is not in the world");
                    leak[0] = new WeakReference<>(level);
                    Worlds.close(server, level);
                    clock[0] = System.nanoTime();
                    // Ce que l'essai tient lui-même ne doit pas retenir le monde fermé.
                    craft[0] = null;
                    player[0] = null;
                }))
                .thenWaitUntil(guard(() -> DimensionProbeGameTests.awaitCollected(helper, server, leak, clock)))
                .thenExecute(guard(() -> {
                    boolean leaked = clock[1] < 0;
                    EriniumSpace.LOGGER.info("dimension D8: the world closed with a craft inside {}", leaked
                            ? "is STILL REACHABLE after 20 s of garbage collections"
                            : "was collected " + clock[1] / 1_000_000 + " ms after its close");
                    if (leaked) {
                        EriniumSpace.LOGGER.info("dimension D8: retention path {}",
                                Retention.describe(server, ((WeakReference<?>) leak[0]).get()));
                    }
                    check(helper, !leaked, "the closed world is still reachable");
                    ServerLevel again = Worlds.create(server, key, FLIGHT, 31L);
                    // La liste des chunks forcés est écrite avec le monde : sans l'enlever d'abord, forcer de nouveau ne
                    // pose aucun billet (le chunk est déjà « forcé » pour Minecraft). Le moteur, lui, remet les billets
                    // à la réouverture (server/Worlds.java) ; ce monde-ci est celui de l'essai.
                    centres.forEach(pos -> again.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false));
                    centres.forEach(pos -> again.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true));
                }))
                .thenWaitUntil(guard(() -> second.until(server.getLevel(key), centres)))
                .thenWaitUntil(guard(() -> check(helper, AxionApi.get().assemblies().byId(id[0]).isPresent(),
                        "the craft did not come back with the reopened world")))
                .thenExecute(guard(() -> {
                    ServerLevel level = server.getLevel(key);
                    Assembly back = need(AxionApi.get().assemblies().byId(id[0]), "craft " + id[0]);
                    double apart = Math.abs(back.transform().position().x - xs[1]);
                    EriniumSpace.LOGGER.info("dimension D8: the craft is back in the reopened world, {} blocks from where it "
                            + "was when the world closed", apart);
                    check(helper, back.entity().level() == level && apart < 6, "the craft came back in "
                            + back.entity().level().dimension().location() + ", " + apart + " blocks away");
                    centres.forEach(pos -> level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false));
                    Worlds.close(server, level);
                    Worlds.erase(server, key);
                }))
                .thenSucceed();
    }

    /**
     * Le chemin du service : un monde où un engin a volé puis est parti se décharge, est ramassé comme un monde vide, et se
     * recharge sans erreur. Sauté sans AxionEngine.
     */
    @GameTest(template = "empty", batch = "dimAxionMemory", timeoutTicks = 2400)
    public static void aWorldWhereACraftFlewIsCollectedOnceUnloaded(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("craft_flew");
        Vec3 at = new Vec3(8.5, 150, 8.5);
        List<BlockPos> centres = flightCentres();
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, Worlds.stem(server, FLIGHT), 32L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] loaded = new CompletableFuture[1];
        Assembly[] craft = new Assembly[1];
        ServerPlayer[] player = new ServerPlayer[1];
        double[] xs = new double[2];
        Object[] leak = new Object[1];
        long[] clock = new long[2];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> centres.forEach(
                        pos -> get(created).setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true))))
                .thenWaitUntil(guard(() -> first.until(get(created), centres)))
                .thenExecute(guard(() -> {
                    player[0] = TestPlayers.connected(helper);
                    player[0].setGameMode(GameType.CREATIVE);
                    player[0].getAbilities().flying = true;
                    player[0].teleportTo(get(created), at.x, at.y, at.z + 6, 0, 0);
                    craft[0] = AxionApi.get().assemblies().spawn(get(created), BUGGY, at, new Quaternionf());
                }))
                .thenWaitUntil(guard(() -> check(helper, craft[0].isValid() && !craft[0].seats().isEmpty()
                        && craft[0].massProperties().isPresent(), "the craft is not simulated yet")))
                .thenExecute(guard(() -> {
                    SeatResult result = craft[0].seat(SEAT, player[0]);
                    check(helper, result.status() == SeatResult.Status.SEATED, "not seated: " + result.status());
                    xs[0] = craft[0].transform().position().x;
                }))
                .thenExecuteFor(40, () -> craft[0].setLinearVelocity(new Vec3(10, 0, 0)))
                .thenExecute(guard(() -> {
                    xs[1] = craft[0].transform().position().x;
                    check(helper, xs[1] - xs[0] > 15, "the craft barely moved: " + (xs[1] - xs[0]) + " blocks");
                    server.getPlayerList().remove(player[0]);
                    craft[0].entity().discard();
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    centres.forEach(pos -> get(created).setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false));
                    leak[0] = new WeakReference<>(get(created));
                    craft[0] = null;
                    player[0] = null;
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
                    EriniumSpace.LOGGER.info("dimension D8: the world where a craft flew {}", leaked
                            ? "is STILL REACHABLE after 20 s of garbage collections"
                            : "was collected " + clock[1] / 1_000_000 + " ms after its unload");
                    if (leaked) {
                        EriniumSpace.LOGGER.info("dimension D8: retention path {}",
                                Retention.describe(server, ((WeakReference<?>) leak[0]).get()));
                    }
                    check(helper, !leaked, "the unloaded world is still reachable");
                    loaded[0] = service.dimensions().load(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, loaded[0], "the reload")))
                .thenExecute(guard(() -> {
                    ServerLevel level = need(get(loaded[0]), "reloaded world");
                    check(helper, server.getLevel(key) == level, "the reloaded world is not the one of the server");
                    centres.forEach(pos -> level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true));
                }))
                .thenWaitUntil(guard(() -> second.until(server.getLevel(key), centres)))
                .thenExecute(guard(() -> {
                    centres.forEach(pos -> server.getLevel(key).setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false));
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Les chunks d'un monde de vol qu'un engin de dix mètres par seconde traverse en quarante ticks. */
    private static List<BlockPos> flightCentres() {
        List<BlockPos> centres = new ArrayList<>();
        for (int x = -1; x <= 2; x++) {
            for (int z = -1; z <= 1; z++) {
                centres.add(new BlockPos(x * 16 + 8, 64, z * 16 + 8));
            }
        }
        return centres;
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

    // Relecture du lot 4 : points 3 et 6

    /** Un monde fermé ne laisse rien aux effets du milieu : ni ses créatures, ni ses objets. */
    @GameTest(template = "empty", batch = "dimForget", timeoutTicks = 1200)
    public static void aClosedWorldIsForgottenByTheEnvironmentEffects(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("forget");
        Chunks.Await ready = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 61L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        ServerLevel[] closed = new ServerLevel[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> get(created).setChunkForced(0, 0, true)))
                .thenWaitUntil(guard(() -> ready.until(get(created), CENTRE)))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    closed[0] = level;
                    var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
                    pig.moveTo(8.5, 100, 8.5, 0, 0);
                    pig.setNoGravity(true);
                    pig.setPersistenceRequired();
                    level.addFreshEntity(pig);
                    var item = new net.minecraft.world.entity.item.ItemEntity(level, 8.5, 100, 8.5,
                            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WOODEN_SWORD), 0, 0, 0);
                    item.setNoGravity(true);
                    level.addFreshEntity(item);
                }))
                .thenIdle(3)
                .thenExecute(guard(() -> {
                    int tracked = SpaceServer.get().environmentTracked(closed[0]);
                    check(helper, tracked >= 2, "the two entities are not tracked: " + tracked);
                    closed[0].setChunkForced(0, 0, false);
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "the unload was refused");
                    int kept = SpaceServer.get().environmentTracked(closed[0]);
                    service.dimensions().remove(key);
                    check(helper, kept == 0, kept + " entities of the closed world are still held");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un monde où une zone du jeu est fixée n'est pas retiré : la zone ne serait plus nulle part. */
    @GameTest(template = "empty", batch = "dimZoneKept", timeoutTicks = 1200)
    public static void aWorldWithAZoneIsNotRemoved(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("zone_kept");
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 62L);
        CompletableFuture<Boolean>[] removed = new CompletableFuture[2];
        fr.eriniumgroup.space.api.zones.Zone[] zone = new fr.eriniumgroup.space.api.zones.Zone[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    zone[0] = service.zones().create(
                            fr.eriniumgroup.space.api.environment.EnvironmentOverride.TYPE,
                            new fr.eriniumgroup.space.core.motion.Anchor(
                                    fr.eriniumgroup.space.core.motion.Ref.level(id(key)),
                                    fr.eriniumgroup.space.core.motion.Motion.fixed(0, 100, 0)),
                            fr.eriniumgroup.space.api.zones.ZoneShapes.sphere(3), new CompoundTag());
                    removed[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, removed[0], "the refused removal")))
                .thenExecute(guard(() -> {
                    refusedWith(helper, removed[0], "in_use");
                    check(helper, server.getLevel(key) != null && service.zones().get(zone[0].id()).isPresent(),
                            "the refusal changed something");
                    service.zones().remove(zone[0].id());
                    removed[1] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, removed[1], "the removal")))
                .thenExecute(guard(() -> check(helper, get(removed[1]), "not removed once the zone is gone")))
                .thenSucceed();
    }
}
