package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.chunks.ChunkHoldRequest;
import fr.eriniumgroup.space.api.chunks.ChunkHoldService;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.dimensions.Phase;
import fr.eriniumgroup.space.core.holds.HoldLedger;
import fr.eriniumgroup.space.core.holds.HoldRecord;
import fr.eriniumgroup.space.mixin.ChunkMapAccessor;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les chunks tenus sans joueur (lot 3, tâche 5, L21) : prises persistantes, billets de {@code ForgeChunkManager}, registre,
 * validateur de chargement, plafonds, échéances, liens avec les mondes et les régions. Chaque essai a ses clés de monde ;
 * ceux qui changent un réglage, remplacent le validateur ou comptent une ressource partagée ont leur lot.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ChunkHoldGameTests {
    private static final ResourceLocation SKY = new ResourceLocation(EriniumSpace.ID, "test_sky");
    private static final Id OVERWORLD = new Id("minecraft", "overworld");

    private ChunkHoldGameTests() {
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

    private static void check(GameTestHelper helper, boolean condition, String message) {
        helper.assertTrue(condition, message);
    }

    private static void done(GameTestHelper helper, CompletableFuture<?> future, String what) {
        helper.assertTrue(future.isDone(), what + " is not done yet");
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static SpaceService service(GameTestHelper helper) {
        return SpaceApi.require(server(helper));
    }

    private static ChunkHoldService holds(GameTestHelper helper) {
        return service(helper).chunks();
    }

    private static Id id(ResourceKey<Level> key) {
        return new Id(key.location().getNamespace(), key.location().getPath());
    }

    private static ResourceKey<Level> key(String name) {
        return Worlds.key("hold_" + name);
    }

    private static LevelStem sky(GameTestHelper helper) {
        return Worlds.stem(server(helper), SKY);
    }

    /** Le milieu d'un chunk, au-dessus du sol : ce qu'attendent {@code isPositionEntityTicking} et {@code Chunks}. */
    private static BlockPos centre(int chunkX, int chunkZ) {
        return new BlockPos(chunkX * 16 + 8, 64, chunkZ * 16 + 8);
    }

    private static boolean ticking(ServerLevel level, int chunkX, int chunkZ) {
        return Chunks.ready(level, centre(chunkX, chunkZ));
    }

    /** Ce qu'il faut pour comprendre un chunk qui reste : chargé, niveau de son billet, billets enregistrés. */
    private static String state(ServerLevel level, int chunkX, int chunkZ) {
        ChunkHolder holder = ((ChunkMapAccessor) level.getChunkSource().chunkMap)
                .eriniumspace$visible(ChunkPos.asLong(chunkX, chunkZ));
        ForcedChunksSavedData saved = level.getDataStorage().get(ForcedChunksSavedData::load, "chunks");
        return "(" + chunkX + ", " + chunkZ + ") loaded " + Chunks.loaded(level, new ChunkPos(chunkX, chunkZ))
                + ", holder level " + (holder == null ? "none" : holder.getTicketLevel()) + ", saved tickets "
                + (saved == null ? "none" : saved.getEntityForcedChunks().getChunks().size() + " loading and "
                        + saved.getEntityForcedChunks().getTickingChunks().size() + " ticking");
    }

    private static HoldLedger ledger() {
        return SpaceServer.get().chunkLedger();
    }

    private static ChunkHold hold(GameTestHelper helper, ResourceKey<Level> key, UUID owner, int minX, int minZ, int maxX,
            int maxZ, boolean ticking) {
        return holds(helper).request(id(key)).chunks(minX, minZ, maxX, maxZ).owner(owner).ticking(ticking).hold();
    }

    private static void refusedWith(GameTestHelper helper, Runnable action, String reason) {
        try {
            action.run();
        } catch (SpaceRefusedException refused) {
            check(helper, refused.reason().path().equals(reason), "expected a refusal \"" + reason + "\", got " + refused);
            return;
        }
        throw new GameTestAssertException("expected a refusal \"" + reason + "\", the request was accepted");
    }

    private static <E extends RuntimeException> void thrown(GameTestHelper helper, Class<E> type, Runnable action,
            String what) {
        try {
            action.run();
        } catch (RuntimeException e) {
            check(helper, type.isInstance(e), what + ": expected " + type.getSimpleName() + ", got " + e);
            return;
        }
        throw new GameTestAssertException(what + ": expected " + type.getSimpleName() + ", nothing was thrown");
    }

    // Tenir des chunks

    /**
     * Une prise garde ses chunks chargés, et qui tournent si elle le demande, sans qu'aucun joueur ne soit là, longtemps
     * après sa demande : le cœur de L21.
     */
    @GameTest(template = "empty", batch = "holdKeep", timeoutTicks = 1500)
    public static void aHoldKeepsChunksLoadedWithoutAPlayer(GameTestHelper helper) {
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        ResourceKey<Level> key = key("keep");
        UUID owner = UUID.randomUUID();
        ChunkHold[] running = new ChunkHold[1];
        ChunkHold[] passive = new ChunkHold[1];
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        List<BlockPos> centres = List.of(centre(20, 20), centre(21, 20), centre(20, 21), centre(21, 21));
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 40L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    check(helper, !Chunks.loaded(level, new ChunkPos(20, 20)),
                            "the chunk was already loaded before the hold: the test would prove nothing");
                    check(helper, level.players().isEmpty(), "a player is in the world");
                    running[0] = hold(helper, key, owner, 20, 20, 21, 21, true);
                    passive[0] = hold(helper, key, owner, 26, 26, 26, 26, false);
                    check(helper, running[0].ticking() && running[0].chunkCount() == 4 && running[0].owner().equals(owner)
                            && running[0].dimension().equals(id(key)) && !running[0].expires(), "the hold read back: "
                            + running[0]);
                    check(helper, !passive[0].ticking(), "a hold that was not asked to tick says it does");
                }))
                .thenWaitUntil(guard(() -> first.until(get(created), centres)))
                .thenWaitUntil(guard(() -> second.untilLoaded(get(created), List.of(new ChunkPos(26, 26)))))
                .thenIdle(100)
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    check(helper, Chunks.ready(level, centres), "the chunks of the hold stopped running");
                    check(helper, Chunks.loaded(level, new ChunkPos(26, 26)), "the chunk of the passive hold was unloaded");
                    EriniumSpace.LOGGER.info("chunk holds: a hold that does not tick, no player near: loaded {}, "
                            + "isPositionEntityTicking {}; a hold that ticks: isPositionEntityTicking {}",
                            Chunks.loaded(level, new ChunkPos(26, 26)), ticking(level, 26, 26), ticking(level, 20, 20));
                    check(helper, level.players().isEmpty(), "a player came");
                    check(helper, holds.get(running[0].id()).equals(Optional.of(running[0])), "get: " + holds.get(running[0].id()));
                    check(helper, holds.heldBy(owner).size() == 2, "heldBy: " + holds.heldBy(owner));
                    check(helper, holds.all().containsAll(List.of(running[0], passive[0])), "all: " + holds.all());
                    check(helper, ledger().get(running[0].id()).isPresent(), "the hold is not in the ledger");
                    check(helper, ForgeChunkManager.hasForcedChunks(level), "Forge holds no ticket for it");
                    holds.releaseAll(owner);
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Relâcher libère les chunks (billets et registre) ; rien n'est retenu en trop ; deux fois ne fait rien de plus. */
    @GameTest(template = "empty", batch = "holdRelease", timeoutTicks = 1500)
    public static void releaseFreesThem(GameTestHelper helper) {
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        ResourceKey<Level> key = key("release");
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        ChunkHold[] mine = new ChunkHold[2];
        ChunkHold[] theirs = new ChunkHold[1];
        Chunks.Await await = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 41L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    // Loin les uns des autres : un chunk tenu garde aussi les deux anneaux autour de lui chargés.
                    mine[0] = hold(helper, key, owner, 20, 20, 20, 20, false);
                    mine[1] = hold(helper, key, owner, 27, 27, 27, 27, false);
                    theirs[0] = hold(helper, key, other, 34, 34, 34, 34, false);
                }))
                .thenWaitUntil(guard(() -> await.untilLoaded(get(created),
                        List.of(new ChunkPos(20, 20), new ChunkPos(27, 27), new ChunkPos(34, 34)))))
                .thenExecute(guard(() -> {
                    holds.release(mine[0].id());
                    check(helper, holds.get(mine[0].id()).isEmpty(), "the hold is still there after release");
                    check(helper, ledger().get(mine[0].id()).isEmpty(), "the ledger still has the hold");
                    holds.release(mine[0].id());
                    holds.release(UUID.randomUUID());
                    check(helper, holds.heldBy(owner).size() == 1, "released twice or released an unknown one changed the count");
                    holds.releaseAll(owner);
                    check(helper, holds.heldBy(owner).isEmpty(), "releaseAll left a hold");
                    holds.releaseAll(owner);
                    check(helper, holds.get(theirs[0].id()).isPresent(), "releasing one owner's holds released another's");
                }))
                .thenWaitUntil(guard(() -> {
                    ServerLevel level = get(created);
                    check(helper, !Chunks.loaded(level, new ChunkPos(20, 20)) && !Chunks.loaded(level, new ChunkPos(27, 27)),
                            "the chunks of the released holds are still loaded: " + state(level, 20, 20) + "; "
                                    + state(level, 27, 27) + "; " + state(level, 34, 34));
                    check(helper, Chunks.loaded(level, new ChunkPos(34, 34)), "the other owner's chunk was unloaded");
                }))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    check(helper, ForgeChunkManager.hasForcedChunks(level), "the tickets of the last hold are gone too early");
                    holds.release(theirs[0].id());
                    check(helper, !ForgeChunkManager.hasForcedChunks(level), "a ticket stayed after the last release");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Le recouvrement d'un rectangle par une boîte de blocs : les chunks qu'elle touche, hauteur exclue. */
    @GameTest(template = "empty", batch = "holdBox", timeoutTicks = 200)
    public static void aBoxIsTheChunksItTouches(GameTestHelper helper) {
        ChunkHoldService holds = holds(helper);
        UUID owner = UUID.randomUUID();
        helper.startSequence()
                .thenExecute(guard(() -> {
                    ChunkHold box = holds.request(OVERWORLD).box(new Box(-1, 0, -1, 15, 300, 16)).owner(owner).hold();
                    check(helper, box.minX() == -1 && box.maxX() == 0 && box.minZ() == -1 && box.maxZ() == 1,
                            "the chunks of the box: " + box);
                    ChunkHold one = holds.request(OVERWORLD).box(new Box(16, 0, 32, 16, 1, 47)).owner(owner).hold();
                    check(helper, one.minX() == 1 && one.maxX() == 1 && one.minZ() == 2 && one.maxZ() == 2,
                            "the chunk of a one-block-wide box: " + one);
                    holds.releaseAll(owner);
                }))
                .thenSucceed();
    }

    // Plafonds et refus

    /** Plafonds par propriétaire et au total, en chunks ; ce qu'un refus laisse ; libérer rend la place. */
    @GameTest(template = "empty", batch = "holdLimits", timeoutTicks = 1500)
    public static void limitsAreEnforced(GameTestHelper helper) {
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        ResourceKey<Level> key = key("limits");
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        long[] base = new long[1];
        Settings.reset();
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 42L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    base[0] = ledger().chunksTotal();
                    Settings.hold(SpaceConfig.HOLD_MAX_PER_OWNER, 4);
                    Settings.hold(SpaceConfig.HOLD_MAX_TOTAL, (int) base[0] + 6);
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    hold(helper, key, first, 0, 0, 3, 0, false);
                    long held = ledger().chunksOf(first);
                    refusedWith(helper, () -> hold(helper, key, first, 10, 0, 10, 0, false), "limit_reached");
                    check(helper, ledger().chunksOf(first) == held && holds.heldBy(first).size() == 1,
                            "a refused hold changed what the owner holds");
                    hold(helper, key, second, 0, 5, 1, 5, false);
                    refusedWith(helper, () -> hold(helper, key, third, 10, 10, 10, 10, false), "limit_reached");
                    check(helper, ledger().chunksTotal() == base[0] + 6, "total: " + ledger().chunksTotal() + ", base " + base[0]);
                    refusedWith(helper, () -> hold(helper, key, second, 7, 7, 7, 7, false), "limit_reached");
                    holds.releaseAll(first);
                    hold(helper, key, third, 10, 10, 10, 10, false);
                    holds.releaseAll(second);
                    holds.releaseAll(third);
                    check(helper, ledger().chunksTotal() == base[0], "chunks still held: " + ledger().chunksTotal());
                    Settings.hold(SpaceConfig.HOLD_ALLOW_TICKING, false);
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    refusedWith(helper, () -> hold(helper, key, first, 0, 0, 0, 0, true), "not_allowed");
                    hold(helper, key, first, 0, 0, 0, 0, false);
                    holds.releaseAll(first);
                    refusedWith(helper,
                            () -> holds.request(new Id(EriniumSpace.ID, "no_such_world")).chunks(0, 0, 0, 0).owner(first).hold(),
                            "unreachable");
                    Settings.reset();
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Ce qui ne peut jamais convenir est refusé à l'appel, sans rien changer ; une demande sert une fois. */
    @GameTest(template = "empty", batch = "holdBad", timeoutTicks = 400)
    public static void badRequestsAreRefusedAtTheCall(GameTestHelper helper) {
        ChunkHoldService holds = holds(helper);
        UUID owner = UUID.randomUUID();
        helper.startSequence()
                .thenExecute(guard(() -> {
                    long before = ledger().chunksTotal();
                    thrown(helper, IllegalArgumentException.class,
                            () -> holds.request(OVERWORLD).chunks(1, 0, 0, 0), "a minimum above its maximum in x");
                    thrown(helper, IllegalArgumentException.class,
                            () -> holds.request(OVERWORLD).chunks(0, 1, 0, 0), "a minimum above its maximum in z");
                    thrown(helper, IllegalArgumentException.class,
                            () -> holds.request(OVERWORLD).chunks(0, 0, 2_000_000, 0), "a zone out of the world");
                    thrown(helper, IllegalArgumentException.class,
                            () -> holds.request(OVERWORLD).chunks(-2_000_000, 0, 0, 0), "a zone out of the world, west");
                    thrown(helper, IllegalArgumentException.class,
                            () -> holds.request(OVERWORLD).box(new Box(0, 0, 0, 40_000_000, 1, 1)), "a box out of the world");
                    thrown(helper, IllegalArgumentException.class, () -> holds.request(OVERWORLD).lifetime(0), "no lifetime");
                    thrown(helper, IllegalArgumentException.class, () -> holds.request(OVERWORLD).lifetime(-1), "a negative lifetime");
                    thrown(helper, IllegalArgumentException.class,
                            () -> holds.request(OVERWORLD).lifetime(Double.NaN), "a lifetime that is not a number");
                    thrown(helper, IllegalArgumentException.class,
                            () -> holds.request(OVERWORLD).reason("x".repeat(ChunkHold.MAX_REASON + 1)), "a reason too long");
                    thrown(helper, NullPointerException.class, () -> holds.request(null), "no dimension");
                    thrown(helper, NullPointerException.class, () -> holds.request(OVERWORLD).owner(null), "no owner");
                    thrown(helper, NullPointerException.class, () -> holds.request(OVERWORLD).reason(null), "no reason");
                    thrown(helper, NullPointerException.class, () -> holds.request(OVERWORLD).box(null), "no box");
                    thrown(helper, IllegalStateException.class,
                            () -> holds.request(OVERWORLD).chunks(0, 0, 0, 0).hold(), "a hold without owner");
                    thrown(helper, IllegalStateException.class,
                            () -> holds.request(OVERWORLD).owner(owner).hold(), "a hold without zone");
                    ChunkHoldRequest once = holds.request(OVERWORLD).chunks(0, 0, 0, 0).owner(owner);
                    once.hold();
                    thrown(helper, IllegalStateException.class, once::hold, "a request used twice");
                    holds.releaseAll(owner);
                    check(helper, ledger().chunksTotal() == before, "a refused request left a hold: " + ledger().chunksTotal());
                    AtomicReference<Throwable> off = new AtomicReference<>();
                    Thread thread = new Thread(() -> {
                        try {
                            holds.request(OVERWORLD);
                        } catch (Throwable e) {
                            off.set(e);
                        }
                    });
                    thread.start();
                    try {
                        thread.join();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    check(helper, off.get() instanceof IllegalStateException, "a call off the server thread: " + off.get());
                }))
                .thenSucceed();
    }

    // Les régions

    /** Une région fait tenir ses chunks ; la retirer relâche la prise (et seulement la sienne). */
    @GameTest(template = "empty", batch = "holdRegion", timeoutTicks = 1500)
    public static void regionRemovalReleasesItsHolds(GameTestHelper helper) {
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        ResourceKey<Level> key = key("region");
        UUID other = UUID.randomUUID();
        Region[] region = new Region[1];
        ChunkHold[] kept = new ChunkHold[1];
        ChunkHold[] foreign = new ChunkHold[1];
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 43L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    region[0] = service.regions().request(RegionGameTests.PLAIN).at(id(key),
                            List.of(new Box(0, 0, 0, 40, 10, 20), new Box(60, 0, 0, 70, 10, 5))).create();
                    kept[0] = service.regions().keepLoaded(region[0].id(), false);
                    check(helper, kept[0].owner().equals(region[0].id()), "the owner of the hold is not the region: " + kept[0]);
                    check(helper, kept[0].minX() == 0 && kept[0].maxX() == 4 && kept[0].minZ() == 0 && kept[0].maxZ() == 1,
                            "the rectangle around every box of the region: " + kept[0]);
                    check(helper, !kept[0].ticking() && kept[0].dimension().equals(id(key)), "the hold: " + kept[0]);
                    foreign[0] = hold(helper, key, other, 9, 9, 9, 9, false);
                    check(helper, holds.heldBy(region[0].id()).equals(List.of(kept[0])), "heldBy: " + holds.heldBy(region[0].id()));
                    thrown(helper, IllegalArgumentException.class, () -> service.regions().keepLoaded(UUID.randomUUID(), false),
                            "keepLoaded of an unknown region");
                    service.regions().remove(region[0].id());
                    check(helper, holds.get(kept[0].id()).isEmpty(), "the hold outlived its region");
                    check(helper, ledger().get(kept[0].id()).isEmpty(), "the ledger kept the hold of a removed region");
                    check(helper, holds.get(foreign[0].id()).isPresent(), "another owner's hold went with the region");
                    holds.releaseAll(other);
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Pas de prise pour une région dont le monde n'est pas chargé. */
    @GameTest(template = "empty", batch = "holdRegionAbsent", timeoutTicks = 800)
    public static void keepLoadedNeedsALoadedWorld(GameTestHelper helper) {
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("region_absent");
        Region[] region = new Region[1];
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 44L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] loaded = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    region[0] = service.regions().request(RegionGameTests.PLAIN).at(id(key),
                            List.of(new Box(0, 0, 0, 4, 4, 4))).create();
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "the world was not unloaded");
                    refusedWith(helper, () -> service.regions().keepLoaded(region[0].id(), false), "unreachable");
                    check(helper, holds(helper).heldBy(region[0].id()).isEmpty(), "a refused keepLoaded left a hold");
                    loaded[0] = service.dimensions().load(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, loaded[0], "the load")))
                .thenExecute(guard(() -> {
                    service.regions().remove(region[0].id());
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un joueur sans droit sur la région est refusé ; son propriétaire et un opérateur passent. */
    @GameTest(template = "empty", batch = "holdRight", timeoutTicks = 800)
    public static void aPlayerNeedsTheRightOnTheRegion(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("right");
        UUID ownerId = UUID.randomUUID();
        Region[] region = new Region[1];
        Region[] unowned = new Region[1];
        ServerPlayer[] players = new ServerPlayer[3];
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 45L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    players[0] = TestPlayers.connected(helper, ownerId);
                    players[1] = TestPlayers.connected(helper);
                    players[2] = TestPlayers.connected(helper);
                    server.getPlayerList().getOps().add(new ServerOpListEntry(players[2].getGameProfile(), 4, false));
                    region[0] = service.regions().request(RegionGameTests.PLAIN).at(id(key),
                            List.of(new Box(0, 0, 0, 4, 4, 4))).owner(Owner.player(ownerId)).create();
                    unowned[0] = service.regions().request(RegionGameTests.PLAIN).at(id(key),
                            List.of(new Box(100, 0, 0, 104, 4, 4))).create();
                    check(helper, !service.regions().mayKeepLoaded(players[1], region[0].id()), "a stranger may");
                    check(helper, service.regions().mayKeepLoaded(players[0], region[0].id()), "the owner may not");
                    check(helper, service.regions().mayKeepLoaded(players[2], region[0].id()), "an operator may not");
                    refusedWith(helper, () -> service.regions().keepLoaded(players[1], region[0].id(), false), "not_allowed");
                    check(helper, holds(helper).heldBy(region[0].id()).isEmpty(), "a refused player left a hold");
                    check(helper, service.regions().keepLoaded(players[0], region[0].id(), false).owner().equals(region[0].id()),
                            "the owner's hold");
                    check(helper, service.regions().keepLoaded(players[2], region[0].id(), false) != null, "the operator's hold");
                    refusedWith(helper, () -> service.regions().keepLoaded(players[0], unowned[0].id(), false), "not_allowed");
                    check(helper, service.regions().keepLoaded(players[2], unowned[0].id(), false) != null,
                            "an operator on a region nobody owns");
                    service.regions().remove(region[0].id());
                    service.regions().remove(unowned[0].id());
                    server.getPlayerList().getOps().remove(players[2].getGameProfile());
                    for (ServerPlayer player : players) {
                        player.connection.disconnect(net.minecraft.network.chat.Component.literal("done"));
                    }
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Échéances

    /**
     * Une prise à durée se relâche d'elle-même, à l'heure du monde réel ; pas avant. Un saut de l'horloge de l'univers (ici une
     * minute, qu'une accélération ×100 000 fait en moins d'une milliseconde) ne la relâche
     * pas : une prise est une ressource de la machine, et le moteur compte sur elle (une pose, une visite) en secondes de machine.
     */
    @GameTest(template = "empty", batch = "holdExpiry", timeoutTicks = 1500)
    public static void anExpiredHoldIsReleased(GameTestHelper helper) {
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        ResourceKey<Level> key = key("expiry");
        UUID owner = UUID.randomUUID();
        ChunkHold[] lasting = new ChunkHold[2];
        long[] asked = new long[1];
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 46L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    asked[0] = System.currentTimeMillis();
                    lasting[0] = holds.request(id(key)).chunks(0, 0, 0, 0).owner(owner).lifetime(2.5).hold();
                    lasting[1] = hold(helper, key, owner, 2, 2, 2, 2, false);
                    check(helper, lasting[0].expires() && Math.abs(lasting[0].expiresAt() - (asked[0] / 1000.0 + 2.5)) < 1.0,
                            "the expiry " + lasting[0].expiresAt() + " for " + asked[0] / 1000.0 + " + 2.5 (real seconds)");
                    check(helper, !lasting[1].expires(), "a hold without lifetime expires");
                    // Le temps de l'univers saute d'une minute (de quoi échoir une prise de 2,5 s comptée à l'heure de l'univers) : ni la prise de 2,5 s ni l'autre n'y perdent rien.
                    SpaceServer.get().simulation().clock().skip(60);
                }))
                .thenIdle(3)
                .thenExecute(guard(() -> {
                    long elapsed = System.currentTimeMillis() - asked[0];
                    check(helper, elapsed < 2400, "three ticks took " + elapsed + " ms: the test cannot tell a jump from the expiry");
                    check(helper, holds.get(lasting[0].id()).isPresent(),
                            "a jump of the universe clock released a hold that has 2.5 real seconds to live, after " + elapsed + " ms");
                    check(helper, holds.get(lasting[1].id()).isPresent(), "a jump of the clock released a hold without lifetime");
                }))
                // La limite de l'essai se compte en ticks, l'échéance en temps réel, et le serveur d'essais enchaîne ses
                // ticks sans pause : chaque tick d'attente dure un temps réel, sans quoi 1500 ticks passent en 2 s.
                .thenWaitUntil(guard(() -> {
                    if (holds.get(lasting[0].id()).isPresent()) {
                        LockSupport.parkNanos(Chunks.PACE_MILLIS * 1_000_000);
                    }
                    check(helper, holds.get(lasting[0].id()).isEmpty(), "the hold is still there "
                            + (System.currentTimeMillis() - asked[0]) + " ms after being asked for 2500 ms");
                }))
                .thenExecute(guard(() -> {
                    check(helper, System.currentTimeMillis() - asked[0] >= 2500, "released after "
                            + (System.currentTimeMillis() - asked[0]) + " ms, before its 2500 ms");
                    check(helper, ledger().get(lasting[0].id()).isEmpty(), "the ledger keeps an expired hold");
                    check(helper, holds.get(lasting[1].id()).isPresent(), "a hold without lifetime went away");
                    check(helper, ForgeChunkManager.hasForcedChunks(get(created)), "the other hold lost its ticket");
                    holds.releaseAll(owner);
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Chargement des mondes : le validateur

    /** Un billet que le registre ne connaît pas (arrêt brutal entre le billet et le registre) est retiré au chargement. */
    @GameTest(template = "empty", batch = "holdValidator", timeoutTicks = 1500)
    public static void aTicketWithoutALedgerEntryIsRemovedAtLoad(GameTestHelper helper) {
        SpaceService service = service(helper);
        ResourceKey<Level> key = key("stray");
        UUID stray = UUID.randomUUID();
        BlockPos block = new BlockPos(3, 70, 3);
        Chunks.Await await = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 47L);
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        CompletableFuture<Optional<ServerLevel>>[] loaded = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    check(helper, ForgeChunkManager.forceChunk(level, EriniumSpace.ID, stray, 20, 20, true, true),
                            "the ticket was not laid");
                    // Un billet de bloc sous notre nom de mod : le moteur n'en pose jamais.
                    check(helper, ForgeChunkManager.forceChunk(level, EriniumSpace.ID, block, 22, 22, true, false),
                            "the block ticket was not laid");
                    check(helper, ForgeChunkManager.hasForcedChunks(level), "no ticket to start from");
                    unloaded[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, get(unloaded[0]), "a world with no hold in the ledger stayed loaded");
                    loaded[0] = service.dimensions().load(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, loaded[0], "the load")))
                .thenExecute(guard(() -> {
                    ServerLevel level = need(get(loaded[0]), "world after the load");
                    check(helper, !ForgeChunkManager.hasForcedChunks(level),
                            "a ticket the ledger does not know is still in the world");
                }))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    ServerLevel level = server(helper).getLevel(key);
                    check(helper, level != null && !ticking(level, 20, 20), "the chunk of the stray ticket runs");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Une prise du registre dont le billet manque est reposée (ici : relue d'un registre écrit à la main). */
    @GameTest(template = "empty", batch = "holdLedger", timeoutTicks = 1500)
    public static void aLedgerEntryWithoutATicketIsReplaced(GameTestHelper helper) {
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        ResourceKey<Level> key = key("replaced");
        UUID id = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        Chunks.Await await = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 48L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    HoldRecord record = new HoldRecord(id, owner, id(key), 20, 20, 20, 20, true, Double.POSITIVE_INFINITY,
                            "written by hand");
                    SpaceServer.get().simulation().store().batch(true, () -> ledger().add(record, 0, 0));
                    check(helper, !ForgeChunkManager.hasForcedChunks(level), "a ticket was there to start with");
                    check(helper, !Chunks.loaded(level, new ChunkPos(20, 20)), "the chunk was loaded to start with");
                    SpaceServer.get().restartHolds();
                    check(helper, holds.get(id).isPresent(), "the restarted service does not know the hold of the ledger");
                }))
                .thenWaitUntil(guard(() -> await.until(get(created), List.of(centre(20, 20)))))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    check(helper, ForgeChunkManager.hasForcedChunks(level), "no ticket was laid for the hold of the ledger");
                    check(helper, holds.all().stream().filter(hold -> hold.id().equals(id)).count() == 1, "the hold is twice there");
                    holds.release(id);
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Un monde fermé (ici par un autre que le service : le monde ne s'est pas rouvert au démarrage, par exemple) garde ses
     * prises : elles ne se perdent pas, le tick ne lève rien, et à sa réouverture le billet est validé (il est au registre,
     * il reste) et le chunk tourne de nouveau.
     */
    @GameTest(template = "empty", batch = "holdSuspended", timeoutTicks = 2000)
    public static void holdsOfAnUnloadedWorldAreSuspendedNotLost(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        ResourceKey<Level> key = key("suspended");
        UUID owner = UUID.randomUUID();
        ChunkHold[] kept = new ChunkHold[1];
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 49L);
        CompletableFuture<Optional<ServerLevel>>[] loaded = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> kept[0] = hold(helper, key, owner, 20, 20, 20, 20, true)))
                .thenWaitUntil(guard(() -> first.until(get(created), List.of(centre(20, 20)))))
                .thenExecute(guard(() -> Worlds.close(server, get(created))))
                .thenIdle(30)
                .thenExecute(guard(() -> {
                    check(helper, server.getLevel(key) == null, "the world is still loaded");
                    check(helper, holds.get(kept[0].id()).equals(Optional.of(kept[0])), "the hold was lost with the world");
                    check(helper, ledger().get(kept[0].id()).isPresent(), "the ledger lost the hold of an absent world");
                    loaded[0] = service.dimensions().load(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, loaded[0], "the load")))
                .thenWaitUntil(guard(() -> second.until(need(get(loaded[0]), "world after the load"), List.of(centre(20, 20)))))
                .thenExecute(guard(() -> {
                    ServerLevel level = need(get(loaded[0]), "world after the load");
                    check(helper, ForgeChunkManager.hasForcedChunks(level), "the ticket of the hold is not back");
                    check(helper, holds.get(kept[0].id()).isPresent(), "the hold is gone after the reopening");
                    holds.release(kept[0].id());
                    check(helper, !ForgeChunkManager.hasForcedChunks(level), "the ticket stayed after the release");
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Ce que Minecraft ne fait pas pour un monde rouvert (sans le moteur) : ni {@code setChunkForced} ni
     * {@code ForgeChunkManager.forceChunk} ne reposent un chunk déjà dans la liste enregistrée, et seul
     * {@code reinstatePersistentChunks} remet les billets. D'où {@code Worlds.open} du moteur, qui l'appelle à chaque
     * ouverture.
     */
    @GameTest(template = "empty", batch = "holdReopen", timeoutTicks = 2000)
    public static void aReopenedWorldDoesNotReinstateItsTicketsByItself(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ResourceKey<Level> key = key("reopened");
        UUID owner = UUID.randomUUID();
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        ServerLevel[] level = new ServerLevel[1];
        boolean[] answers = new boolean[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    // Un billet que le registre ne connaît pas : le validateur du moteur le retirerait.
                    ForgeChunkManager.setForcedChunkLoadingCallback(EriniumSpace.ID, (world, tickets) -> {
                    });
                    level[0] = Worlds.create(server, key, SKY, 50L);
                    check(helper, ForgeChunkManager.forceChunk(level[0], EriniumSpace.ID, owner, 0, 0, true, true),
                            "the ticket was not laid");
                    level[0].setChunkForced(1, 0, true);
                }))
                .thenWaitUntil(guard(() -> first.until(level[0], List.of(centre(0, 0), centre(1, 0)))))
                .thenExecute(guard(() -> {
                    Worlds.close(server, level[0]);
                    level[0] = Worlds.create(server, key, SKY, 50L);
                    answers[0] = level[0].setChunkForced(1, 0, true);
                    answers[1] = ForgeChunkManager.forceChunk(level[0], EriniumSpace.ID, owner, 0, 0, true, true);
                    check(helper, !answers[0], "setChunkForced answered true for a chunk already in the saved list");
                    check(helper, !answers[1], "forceChunk answered true for a ticket already in the saved data");
                }))
                .thenIdle(60)
                .thenExecute(guard(() -> {
                    check(helper, !ticking(level[0], 0, 0), "the chunk of the ticket runs without reinstatePersistentChunks");
                    check(helper, !ticking(level[0], 1, 0), "the /forceload chunk runs without being put back");
                    ForcedChunksSavedData saved = level[0].getDataStorage().get(ForcedChunksSavedData::load, "chunks");
                    check(helper, saved != null, "the saved list is gone");
                    ForgeChunkManager.reinstatePersistentChunks(level[0], saved);
                    level[0].setChunkForced(1, 0, false);
                    level[0].setChunkForced(1, 0, true);
                }))
                .thenWaitUntil(guard(() -> second.until(level[0], List.of(centre(0, 0), centre(1, 0)))))
                .thenExecute(guard(() -> {
                    ForgeChunkManager.forceChunk(level[0], EriniumSpace.ID, owner, 0, 0, false, true);
                    level[0].setChunkForced(1, 0, false);
                    Worlds.close(server, level[0]);
                    Worlds.erase(server, key);
                    SpaceServer.registerChunkValidation();
                }))
                .thenSucceed();
    }

    // Mondes et prises

    /** Un monde qui a des prises ne se décharge pas ; le retirer les relâche. */
    @GameTest(template = "empty", batch = "holdWorld", timeoutTicks = 1500)
    public static void aWorldWithHoldsIsNotUnloadedButRemovalFreesThem(GameTestHelper helper) {
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        ResourceKey<Level> key = key("world");
        UUID owner = UUID.randomUUID();
        ChunkHold[] kept = new ChunkHold[1];
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 51L);
        CompletableFuture<Boolean>[] unload = new CompletableFuture[1];
        CompletableFuture<Boolean>[] removal = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> {
                    kept[0] = hold(helper, key, owner, 20, 20, 21, 21, false);
                    unload[0] = service.dimensions().unload(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, unload[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(helper, !get(unload[0]), "a world with a chunk hold was unloaded");
                    check(helper, get(created).getServer().getLevel(key) != null, "the refused unload closed the world");
                    check(helper, holds.get(kept[0].id()).isPresent(), "the refused unload released the hold");
                    removal[0] = service.dimensions().remove(key);
                }))
                .thenWaitUntil(guard(() -> done(helper, removal[0], "the removal")))
                .thenExecute(guard(() -> {
                    check(helper, get(removal[0]), "the removal was refused");
                    check(helper, holds.get(kept[0].id()).isEmpty(), "the hold outlived the world");
                    check(helper, ledger().get(kept[0].id()).isEmpty(), "the ledger kept the hold of a removed world");
                    check(helper, need(SpaceServer.get().dimensionRecords().get(id(key)), "record").phase() == Phase.REMOVED,
                            "the world is not removed");
                }))
                .thenSucceed();
    }

    // Lots abandonnés

    /** Un lot abandonné rend le registre tel qu'il était, et ne touche ni aux billets ni à la file de pose. */
    @GameTest(template = "empty", batch = "holdAbandoned", timeoutTicks = 1500)
    public static void anAbandonedBatchRestoresTheLedger(GameTestHelper helper) {
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        SpaceServer space = SpaceServer.get();
        ResourceKey<Level> key = key("abandoned");
        UUID owner = UUID.randomUUID();
        ChunkHold[] kept = new ChunkHold[1];
        Chunks.Await await = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 52L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenExecute(guard(() -> kept[0] = hold(helper, key, owner, 20, 20, 20, 20, true)))
                .thenWaitUntil(guard(() -> await.until(get(created), List.of(centre(20, 20)))))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    HoldLedger ledger = ledger();
                    long total = ledger.chunksTotal();
                    // La demande et la libération du service, dans un lot qui échoue : rien ne reste, rien ne part.
                    ChunkHold[] made = new ChunkHold[1];
                    try {
                        space.simulation().store().batch(true, () -> {
                            made[0] = hold(helper, key, owner, 27, 27, 27, 27, false);
                            holds.release(kept[0].id());
                            throw new IllegalStateException("abandoned on purpose");
                        });
                        throw new AssertionError("the batch did not fail");
                    } catch (IllegalStateException expected) {
                        check(helper, expected.getMessage().equals("abandoned on purpose"), "another failure: " + expected);
                    }
                    check(helper, ledger.get(made[0].id()).isEmpty() && holds.get(made[0].id()).isEmpty(),
                            "the hold made in the abandoned batch is still there");
                    check(helper, holds.get(kept[0].id()).equals(Optional.of(kept[0])), "the abandoned release took the hold away");
                    check(helper, ledger.chunksTotal() == total, "the totals changed: " + ledger.chunksTotal() + " for " + total);
                    check(helper, ForgeChunkManager.hasForcedChunks(level), "the abandoned release took its ticket away");
                    check(helper, ticking(level, 20, 20), "the chunk stopped running");
                }))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    ServerLevel level = get(created);
                    check(helper, !Chunks.loaded(level, new ChunkPos(27, 27)), "the chunk of an abandoned hold was laid and loaded");
                    holds.releaseAll(owner);
                    service.dimensions().remove(key);
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Mesure

    /**
     * Ce que coûtent cent chunks vides tenus : millisecondes par tick sans, avec cent chunks qui sont seulement chargés,
     * puis avec cent chunks qui tournent, et le temps de la pose. Une mesure, pas une limite.
     */
    @GameTest(template = "empty", batch = "holdCost", timeoutTicks = 6000)
    public static void measureHundredHeldChunks(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ChunkHoldService holds = holds(helper);
        ResourceKey<Level> key = key("cost");
        UUID owner = UUID.randomUUID();
        List<ChunkPos> all = new ArrayList<>();
        List<BlockPos> centres = new ArrayList<>();
        for (int x = 0; x < 10; x++) {
            for (int z = 0; z < 10; z++) {
                all.add(new ChunkPos(20 + x, 20 + z));
                centres.add(centre(20 + x, 20 + z));
            }
        }
        double[] millis = new double[3];
        long[] began = new long[1];
        double[] laid = new double[2];
        ChunkHold[] kept = new ChunkHold[1];
        Chunks.Await loading = new Chunks.Await(helper);
        Chunks.Await running = new Chunks.Await(helper);
        CompletableFuture<ServerLevel> created = service.dimensions().create(key, sky(helper), 53L);
        helper.startSequence()
                .thenWaitUntil(guard(() -> done(helper, created, "the creation")))
                .thenIdle(120)
                .thenExecute(guard(() -> {
                    millis[0] = server.getAverageTickTime();
                    began[0] = System.nanoTime();
                    kept[0] = hold(helper, key, owner, 20, 20, 29, 29, false);
                }))
                .thenWaitUntil(guard(() -> loading.untilLoaded(get(created), all)))
                .thenExecute(guard(() -> laid[0] = (System.nanoTime() - began[0]) / 1e6))
                .thenIdle(120)
                .thenExecute(guard(() -> {
                    millis[1] = server.getAverageTickTime();
                    holds.release(kept[0].id());
                }))
                .thenWaitUntil(guard(() -> check(helper, all.stream().noneMatch(chunk -> Chunks.loaded(get(created), chunk)),
                        "the chunks of the first hold are still loaded")))
                .thenExecute(guard(() -> {
                    began[0] = System.nanoTime();
                    kept[0] = hold(helper, key, owner, 20, 20, 29, 29, true);
                }))
                .thenWaitUntil(guard(() -> running.until(get(created), centres)))
                .thenExecute(guard(() -> laid[1] = (System.nanoTime() - began[0]) / 1e6))
                .thenIdle(120)
                .thenExecute(guard(() -> {
                    millis[2] = server.getAverageTickTime();
                    holds.release(kept[0].id());
                    service.dimensions().remove(key);
                    EriniumSpace.LOGGER.info("chunk holds: 100 empty chunks of a void-like world held ({} per tick laid at most): "
                            + "{} ms per tick without a hold, {} ms with the 100 chunks only loaded, {} ms with them ticking "
                            + "(average tick time of the last 100 ticks); laid and loaded in {} ms, laid and ticking in {} ms "
                            + "(one measure, not a limit)", SpaceConfig.HOLD_LAID_PER_TICK.get(),
                            String.format("%.2f", millis[0]), String.format("%.2f", millis[1]),
                            String.format("%.2f", millis[2]), String.format("%.0f", laid[0]), String.format("%.0f", laid[1]));
                }))
                .thenIdle(3)
                .thenSucceed();
    }
}
