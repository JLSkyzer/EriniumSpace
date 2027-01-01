package fr.eriniumgroup.space.gametest;

import static fr.eriniumgroup.space.gametest.DimensionGameTests.guard;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.dimensions.DimensionService;
import fr.eriniumgroup.space.api.event.CellEraseEvent;
import fr.eriniumgroup.space.api.event.RegionRemoveEvent;
import fr.eriniumgroup.space.api.regions.CellRelease;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Ce que deviennent les parcelles d'une région disparue, quand un mod en décide. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class CellReleaseGameTests {
    /** Ses parcelles restent telles quelles. */
    static final Id KEEPING = new Id(EriniumSpace.ID, "test_keeping_region");
    /** Ses parcelles sont gardées. */
    static final Id RESERVING = new Id(EriniumSpace.ID, "test_reserving_region");
    /** En parcelles, elle ne sort pas des siennes : le défaut. */
    static final Id HOMEBODY = new Id(EriniumSpace.ID, "test_homebody_region");
    static final Id CELLS = new Id(EriniumSpace.ID, "test");
    /** Un espace de petites parcelles dans un monde que l'essai crée, ferme et retire. */
    static final Id ASIDE = new Id(EriniumSpace.ID, "test_aside");
    /** Dans le même monde, des parcelles de 24 blocs qui se touchent : deux voisines ont un morceau en commun. */
    static final Id NARROW = new Id(EriniumSpace.ID, "test_narrow");
    static final ResourceKey<Level> ASIDE_WORLD = Worlds.key("dim_parcels");

    static void declare(RegisterSpaceEvent event) {
        event.regionType(type(KEEPING));
        event.regionType(type(RESERVING));
        event.regionType(type(HOMEBODY));
    }

    private static RegionType type(Id id) {
        return new RegionType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public CellRelease releaseCells(Region region) {
                return id.equals(KEEPING) ? CellRelease.KEEP
                        : id.equals(RESERVING) ? CellRelease.RESERVE : CellRelease.ERASE;
            }

            @Override
            public boolean mayLeaveCells(Region region) {
                return id.equals(KEEPING);
            }
        };
    }

    static RegionService regions(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer()).regions();
    }

    static ServerLevel level(GameTestHelper helper, Region region) {
        return helper.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(region.dimension().namespace(), region.dimension().path())));
    }

    static BlockPos centre(Region region, int up) {
        Box box = region.boxes().get(0);
        return new BlockPos((box.minX() + box.maxX()) / 2, 120 + up, (box.minZ() + box.maxZ()) / 2);
    }

    private static boolean refused(Runnable action) {
        try {
            action.run();
            return false;
        } catch (SpaceRefusedException e) {
            return true;
        }
    }

    /** Une région sort de ses parcelles si son type le permet. */
    @GameTest(template = "empty", batch = "cell_release", timeoutTicks = 100)
    public static void aRegionMayBeDrawnOutsideItsCells(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region roaming = regions.request(KEEPING).inSpace(CELLS, 1, 1).create();
        Region homebody = regions.request(HOMEBODY).inSpace(CELLS, 1, 1).create();
        Box own = roaming.boxes().get(0);
        Box away = new Box(own.minX(), 0, own.minZ() + 70_000, own.minX() + 4, 8, own.minZ() + 70_004);
        boolean left = !refused(() -> regions.setBoxes(roaming.id(), List.of(away)));
        boolean held = refused(() -> regions.setBoxes(homebody.id(), List.of(new Box(away.minX() + 100, 0, away.minZ(),
                away.maxX() + 100, 8, away.maxZ()))));
        regions.remove(roaming.id());
        regions.remove(homebody.id());
        helper.assertTrue(left && held, "roaming left " + left + ", homebody held " + held);
        helper.succeed();
    }

    /** Parcelles gardées : ni redonnées ni recouvertes, reprises avec leurs blocs, puis libérées. */
    @GameTest(template = "empty", batch = "cell_release", timeoutTicks = 100)
    public static void reservedCellsWaitForTheirNextRegion(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region gone = regions.request(RESERVING).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, gone);
        BlockPos left = centre(gone, 0);
        space.getChunkAt(left);
        space.setBlockAndUpdate(left, Blocks.DIAMOND_BLOCK.defaultBlockState());
        regions.remove(gone.id());
        boolean kept = regions.reservedCells().containsKey(gone.id());
        Region next = regions.request(HOMEBODY).inSpace(CELLS, 1, 1).create();
        boolean givenAway = next.boxes().get(0).equals(gone.boxes().get(0));
        boolean covered = !refused(() -> regions.request(KEEPING).at(gone.dimension(),
                List.of(new Box(left.getX(), left.getY(), left.getZ(), left.getX(), left.getY(), left.getZ())))
                .create());
        Region again = regions.request(RESERVING).inReserved(gone.id()).create();
        boolean claimed = again.boxes().equals(gone.boxes()) && !regions.reservedCells().containsKey(gone.id())
                && space.getBlockState(left).is(Blocks.DIAMOND_BLOCK);
        boolean twice = !refused(() -> regions.request(RESERVING).inReserved(gone.id()).create());
        regions.remove(again.id());
        boolean freed = regions.freeReserved(again.id(), false) && regions.reservedCells().get(again.id()) == null;
        boolean unknown = regions.freeReserved(UUID.randomUUID(), true);
        regions.remove(next.id());
        space.setBlockAndUpdate(left, Blocks.AIR.defaultBlockState());
        helper.assertTrue(kept && !givenAway && !covered && claimed && !twice && freed && !unknown, "kept " + kept
                + ", given away " + givenAway + ", covered " + covered + ", claimed " + claimed + ", claimed twice "
                + twice + ", freed " + freed + ", unknown " + unknown);
        helper.succeed();
    }

    /** Un écouteur choisit ce que l'effacement laisse ; un autre, au retrait, ce que deviennent les parcelles. */
    @GameTest(template = "empty", batch = "cell_release_erase", timeoutTicks = 6000)
    public static void listenersDecideWhatIsErased(GameTestHelper helper) {
        Settings.reset();
        RegionService regions = regions(helper);
        Region gone = regions.request(RegionGameTests.PLAIN).inSpace(CELLS, 1, 1).create();
        Region spared = regions.request(RegionGameTests.PLAIN).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, gone);
        BlockPos chest = centre(gone, 0);
        BlockPos stone = chest.offset(2, 0, 0);
        BlockPos other = centre(spared, 0);
        space.getChunkAt(chest);
        space.getChunkAt(other);
        space.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        space.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        space.setBlockAndUpdate(other, Blocks.STONE.defaultBlockState());
        List<String> seen = new ArrayList<>();
        Consumer<CellEraseEvent.Block> erasing = event -> {
            if (event.region().equals(gone.id()) && event.pos().equals(chest)) {
                seen.add(event.blockEntity() == null ? "no block entity" : "chest");
                event.setCanceled(true);
            }
        };
        Consumer<RegionRemoveEvent> removing = event -> {
            if (event.region().id().equals(spared.id())) {
                event.setCells(CellRelease.KEEP);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(erasing);
        MinecraftForge.EVENT_BUS.addListener(removing);
        regions.remove(gone.id());
        regions.remove(spared.id());
        boolean waits = RegionGameTests.awaitingErasure(regions, gone);
        boolean keptWaits = RegionGameTests.awaitingErasure(regions, spared);
        helper.startSequence()
                // La pierre peut être dans le morceau voisin, vidé avant celui du coffre.
                .thenWaitUntil(() -> helper.assertTrue(space.getBlockState(stone).isAir() && !seen.isEmpty(),
                        "not emptied yet"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(erasing);
                    MinecraftForge.EVENT_BUS.unregister(removing);
                    boolean chestKept = space.getBlockState(chest).is(Blocks.CHEST);
                    boolean untouched = space.getBlockState(other).is(Blocks.STONE);
                    space.removeBlockEntity(chest);
                    space.setBlockAndUpdate(chest, Blocks.AIR.defaultBlockState());
                    space.setBlockAndUpdate(other, Blocks.AIR.defaultBlockState());
                    helper.assertTrue(chestKept && untouched && seen.equals(List.of("chest")), "chest kept "
                            + chestKept + ", kept parcel untouched " + untouched + ", asked " + seen);
                    helper.assertTrue(waits && !keptWaits, "waiting to be emptied: the parcel to empty " + waits
                            + ", the kept one " + keptWaits);
                })
                .thenSucceed();
    }

    /**
     * Une allure du vidage : ses trois réglages, le temps que prend chaque morceau, et combien doivent l'être dans le tic le plus
     * chargé.
     */
    private record Pace(int nanos, int perTick, int held, int millisPerChunk, int least, int most) {
    }

    /** Les morceaux qui portent un bloc, plus que ce que le vidage tient par défaut. */
    private static final int FILLED = 40;

    @GameTest(template = "empty", batch = "cell_release_per_tick", timeoutTicks = 6000)
    public static void theChunksEmptiedPerTickAreASetting(GameTestHelper helper) {
        emptied(helper, new Pace(0, 3, 0, 0, 3, 3), new Pace(0, 0, 0, 0, FILLED, FILLED));
    }

    @GameTest(template = "empty", batch = "cell_release_held", timeoutTicks = 6000)
    public static void theChunksHeldWhileEmptyingAreASetting(GameTestHelper helper) {
        emptied(helper, new Pace(0, 0, 3, 0, 3, 3), new Pace(0, 0, 0, 0, FILLED, FILLED));
    }

    /** Une nanoseconde : un morceau par tic, et la parcelle finit quand même. */
    @GameTest(template = "empty", batch = "cell_release_time", timeoutTicks = 6000)
    public static void theTimeSpentEmptyingIsASetting(GameTestHelper helper) {
        emptied(helper, new Pace(1, 0, 0, 3, 1, 1), new Pace(20_000_000, 0, 0, 3, 2, 7),
                new Pace(0, 0, 0, 3, FILLED, FILLED));
    }

    /**
     * Vide une parcelle à chacune de ces allures. Tous les morceaux qui portent un bloc sont déjà en mémoire : aucun n'attend
     * le disque, seuls les réglages les retiennent.
     */
    private static void emptied(GameTestHelper helper, Pace... paces) {
        Settings.reset();
        RegionService regions = regions(helper);
        GameTestSequence sequence = helper.startSequence();
        for (Pace pace : paces) {
            Region[] gone = new Region[1];
            List<ChunkPos> filled = new ArrayList<>();
            Map<Integer, Integer> byTick = new HashMap<>();
            Consumer<CellEraseEvent.Block> erasing = event -> {
                if (event.region().equals(gone[0].id())) {
                    byTick.merge(event.level().getServer().getTickCount(), 1, Integer::sum);
                    for (long end = System.nanoTime() + pace.millisPerChunk() * 1_000_000L; System.nanoTime() < end; ) {
                        Thread.onSpinWait();
                    }
                }
            };
            sequence = sequence
                    .thenExecute(() -> {
                        Settings.hold(SpaceConfig.ERASE_NANOS_PER_TICK, Integer.valueOf(pace.nanos()));
                        Settings.hold(SpaceConfig.ERASE_CHUNKS_PER_TICK, Integer.valueOf(pace.perTick()));
                        Settings.hold(SpaceConfig.ERASE_CHUNKS_HELD, Integer.valueOf(pace.held()));
                        gone[0] = regions.request(HOMEBODY).inSpace(CELLS, 1, 1).create();
                        ChunkPos centre = new ChunkPos(centre(gone[0], 0));
                        for (int i = 0; i < FILLED; i++) {
                            filled.add(new ChunkPos(centre.x + i % 8 - 4, centre.z + i / 8 - 2));
                        }
                        filled.forEach(at -> level(helper, gone[0]).setChunkForced(at.x, at.z, true));
                    })
                    .thenWaitUntil(() -> helper.assertTrue(Settings.settled() && filled.stream()
                            .allMatch(at -> level(helper, gone[0]).areEntitiesLoaded(at.toLong())), "not loaded yet"))
                    .thenExecute(() -> {
                        filled.forEach(at -> level(helper, gone[0]).setBlockAndUpdate(at.getMiddleBlockPosition(120),
                                Blocks.STONE.defaultBlockState()));
                        MinecraftForge.EVENT_BUS.addListener(erasing);
                        regions.remove(gone[0].id());
                    })
                    .thenWaitUntil(() -> helper.assertTrue(!RegionGameTests.awaitingErasure(regions, gone[0]),
                            "still waiting to be emptied at " + pace + ": " + byTick))
                    .thenExecute(() -> {
                        MinecraftForge.EVENT_BUS.unregister(erasing);
                        Settings.reset();
                        filled.forEach(at -> level(helper, gone[0]).setChunkForced(at.x, at.z, false));
                        int total = byTick.values().stream().mapToInt(Integer::intValue).sum();
                        int most = byTick.values().stream().mapToInt(Integer::intValue).max().orElse(0);
                        helper.assertTrue(total == FILLED && most >= pace.least() && most <= pace.most(), total
                                + " chunks emptied, " + most + " in one tick, at " + pace);
                    });
        }
        sequence.thenSucceed();
    }

    // Une parcelle qu'on n'arrive pas à vider

    /** Ses blocs ne se lisent plus : Minecraft refait le morceau, il est vidé comme les autres, et c'est dit une fois. */
    @GameTest(template = "empty", batch = "cell_release_unreadable", timeoutTicks = 6000)
    public static void anUnreadableChunkDoesNotHoldTheOthersBack(GameTestHelper helper) {
        Settings.reset();
        RegionService regions = regions(helper);
        Region broken = regions.request(HOMEBODY).inSpace(CELLS, 1, 1).create();
        Region next = regions.request(HOMEBODY).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, broken);
        // Le premier morceau de la parcelle : demander un voisin avant lui le ferait refaire par Minecraft, et se lire à nouveau.
        List<BlockPos> left = List.of(new BlockPos(broken.boxes().get(0).minX(), 100, broken.boxes().get(0).minZ()),
                centre(next, 0));
        ChunkPos lost = new ChunkPos(left.get(0));
        List<CompletableFuture<Void>> written = new ArrayList<>();
        Logs logs = new Logs();
        left.forEach(at -> {
            space.getChunkAt(at);
            space.setBlockAndUpdate(at, Blocks.GOLD_BLOCK.defaultBlockState());
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(left.stream().allMatch(at -> StoredChunk.gone(space, new ChunkPos(at))),
                        "still loaded"))
                .thenExecute(() -> written.add(StoredChunk.written(space)))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, written.get(0), "the writing"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    StoredChunk.damage(space, StoredChunk.BLOCKS, lost);
                    regions.remove(broken.id());
                    regions.remove(next.id());
                }))
                .thenWaitUntil(() -> helper.assertTrue(!RegionGameTests.awaitingErasure(regions, next),
                        "the parcel behind the unreadable one is still waiting"))
                .thenWaitUntil(() -> helper.assertTrue(!RegionGameTests.awaitingErasure(regions, broken),
                        "the unreadable one is still waiting"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    logs.close();
                    helper.assertTrue(left.stream().allMatch(at -> space.getBlockState(at).isAir()), "a block survived");
                    int said = logs.said("blocks of chunk " + lost);
                    helper.assertTrue(said == 1, "the unreadable chunk was said " + said + " time(s)");
                }))
                .thenSucceed();
    }

    /**
     * Ses entités ne se lisent plus : Minecraft les attend alors jusqu'à ce que le monde se rouvre. La parcelle est mise de
     * côté, les autres passent, et son monde se décharge ; le fichier remis et le monde rouvert, elle est vidée.
     */
    @GameTest(template = "empty", batch = "cell_release_entities", timeoutTicks = 12_000)
    public static void aParcelWhoseEntitiesCannotBeReadIsSetAsideUntilItsWorldIsOpenedAgain(GameTestHelper helper) {
        RegionService regions = regions(helper);
        DimensionService dimensions = SpaceApi.require(helper.getLevel().getServer()).dimensions();
        DockingGameTests.Said check = new DockingGameTests.Said(helper.getLevel().getServer(), 4);
        Logs logs = new Logs();
        ServerLevel[] world = new ServerLevel[1];
        Region[] parcels = new Region[2];
        ChunkPos[] chunks = new ChunkPos[2];
        UUID[] left = new UUID[1];
        StoredChunk[] damaged = new StoredChunk[1];
        ArmorStand[] late = new ArmorStand[1];
        Rescue[] rescue = new Rescue[1];
        long[] since = new long[1];
        CompletableFuture<?>[] asked = new CompletableFuture<?>[1];
        nothingToEmpty(helper)
                .thenExecute(() -> asked[0] = dimensions.create(ASIDE_WORLD, DimensionGameTests.sky(helper), 60L))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked[0], "the creation"))
                .thenWaitUntil(() -> noneToEmpty(helper))
                .thenExecute(DimensionGameTests.guard(() -> {
                    world[0] = (ServerLevel) DimensionGameTests.get(asked[0]);
                    for (int i = 0; i < 2; i++) {
                        parcels[i] = regions.request(HOMEBODY).inSpace(ASIDE, 1, 1).create();
                        chunks[i] = new ChunkPos(centre(parcels[i], 0));
                        world[0].setChunkForced(chunks[i].x, chunks[i].z, true);
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(world[0].areEntitiesLoaded(chunks[0].toLong())
                        && world[0].areEntitiesLoaded(chunks[1].toLong()), "not read yet"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    left[0] = stand(world[0], centre(parcels[0], 0)).getUUID();
                    for (int i = 0; i < 2; i++) {
                        world[0].setBlockAndUpdate(centre(parcels[i], 0), Blocks.GOLD_BLOCK.defaultBlockState());
                        world[0].setChunkForced(chunks[i].x, chunks[i].z, false);
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(StoredChunk.gone(world[0], chunks[0])
                        && StoredChunk.gone(world[0], chunks[1]), "still loaded"))
                .thenExecute(() -> asked[0] = StoredChunk.written(world[0]))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked[0], "the writing"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(0));
                    damaged[0] = StoredChunk.damage(world[0], StoredChunk.ENTITIES, chunks[0]);
                    regions.remove(parcels[0].id());
                    regions.remove(parcels[1].id());
                }))
                // Sans fin : plus longtemps que le délai qui suit.
                .thenIdle(600)
                .thenExecute(() -> {
                    helper.assertTrue(RegionGameTests.awaitingErasure(regions, parcels[0])
                            && RegionGameTests.awaitingErasure(regions, parcels[1])
                            && logs.said(parcels[0].id().toString()) == 0, "set aside, though it may wait for ever");
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(20));
                    since[0] = helper.getTick();
                })
                .thenWaitUntil(() -> helper.assertTrue(!RegionGameTests.awaitingErasure(regions, parcels[1]),
                        "the parcel behind the unreadable one is still waiting"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    long took = helper.getTick() - since[0];
                    helper.assertTrue(took < 1500, "the next parcel was emptied after " + took + " ticks, not 20 seconds");
                    helper.assertTrue(RegionGameTests.awaitingErasure(regions, parcels[0]), "given again without being emptied");
                    Region other = regions.request(HOMEBODY).inSpace(ASIDE, 1, 1).create();
                    boolean given = other.boxes().equals(parcels[0].boxes());
                    regions.remove(other.id());
                    helper.assertTrue(!given, "the parcel set aside was given to a new region");
                    int said = logs.said(parcels[0].id().toString());
                    helper.assertTrue(said == 1, "the log said it " + said + " time(s)");
                    check.run("space check");
                    helper.assertTrue(check.said.stream().filter(line -> line.contains(parcels[0].id().toString())
                            && line.contains(chunks[0].toString()) && line.contains("entities/r.")).count() == 1,
                            "the check: " + check.said);
                    // Arrivée là depuis : Minecraft ne l'écrirait jamais, et attendrait sans fin en sauvegardant le monde.
                    late[0] = stand(world[0], centre(parcels[0], 5));
                    rescue[0] = new Rescue(world[0], chunks[0]);
                }))
                // Celle qu'on vient de rendre retient encore son monde ; celle qui est de côté, non.
                .thenWaitUntil(DimensionGameTests.guard(() -> {
                    if (asked[0].isDone() && !Boolean.TRUE.equals(asked[0].join())) {
                        asked[0] = dimensions.unload(ASIDE_WORLD);
                    }
                    helper.assertTrue(asked[0].isDone() && Boolean.TRUE.equals(asked[0].join()),
                            "a parcel set aside keeps its world loaded");
                }))
                .thenExecute(DimensionGameTests.guard(() -> {
                    helper.assertTrue(!rescue[0].needed(), "the server was stuck in the saving of the world for "
                            + Rescue.SECONDS + " s, and would have stayed there");
                    rescue[0].close();
                    helper.assertTrue(late[0].getRemovalReason() == Entity.RemovalReason.DISCARDED,
                            "an entity of a parcel to empty left as " + late[0].getRemovalReason());
                    damaged[0].restore();
                    asked[0] = dimensions.load(ASIDE_WORLD);
                }))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked[0], "the loading"))
                .thenExecute(DimensionGameTests.guard(() -> world[0] = (ServerLevel) ((Optional<?>) DimensionGameTests
                        .get(asked[0])).orElseThrow()))
                .thenWaitUntil(() -> helper.assertTrue(!RegionGameTests.awaitingErasure(regions, parcels[0]),
                        "not emptied once its file was put back"))
                .thenExecute(() -> world[0].setChunkForced(chunks[0].x, chunks[0].z, true))
                .thenWaitUntil(() -> helper.assertTrue(world[0].areEntitiesLoaded(chunks[0].toLong()), "not read back"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    logs.close();
                    boolean survived = world[0].getEntity(left[0]) != null || world[0].getEntity(late[0].getUUID()) != null
                            || !world[0].getBlockState(centre(parcels[0], 0)).isAir();
                    world[0].setChunkForced(chunks[0].x, chunks[0].z, false);
                    helper.assertTrue(!survived, "what was in the parcel survived");
                    check.said.clear();
                    check.run("space check");
                    helper.assertTrue(check.said.stream().noneMatch(line -> line.contains(parcels[0].id().toString())),
                            "still in the check: " + check.said);
                    Settings.reset();
                    asked[0] = dimensions.remove(ASIDE_WORLD);
                }))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked[0], "the removal"))
                .thenExecute(DimensionGameTests.guard(() -> DimensionGameTests.get(asked[0])))
                .thenSucceed();
    }

    /** Une entité dont le mod échoue à la retirer : sa parcelle laisse passer les autres et se retente, dite une fois. */
    @GameTest(template = "empty", batch = "cell_release_throwing", timeoutTicks = 12_000)
    public static void anEntityThatCannotBeRemovedPutsItsParcelAside(GameTestHelper helper) {
        RegionService regions = regions(helper);
        DockingGameTests.Said check = new DockingGameTests.Said(helper.getLevel().getServer(), 4);
        Logs logs = new Logs();
        Region[] parcels = new Region[2];
        Stubborn[] stubborn = new Stubborn[1];
        ArmorStand[] late = new ArmorStand[1];
        int[] tries = new int[1];
        nothingToEmpty(helper)
                .thenExecute(() -> {
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    for (int i = 0; i < 2; i++) {
                        parcels[i] = regions.request(HOMEBODY).inSpace(CELLS, 1, 1).create();
                        force(level(helper, parcels[i]), parcels[i], true);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(loaded(level(helper, parcels[0]), parcels[0])
                        && loaded(level(helper, parcels[1]), parcels[1]), "not read yet"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    ServerLevel space = level(helper, parcels[0]);
                    stubborn[0] = new Stubborn(space, centre(parcels[0], 0));
                    space.addFreshEntity(stubborn[0]);
                    space.setBlockAndUpdate(centre(parcels[1], 0), Blocks.GOLD_BLOCK.defaultBlockState());
                    regions.remove(parcels[0].id());
                    regions.remove(parcels[1].id());
                }))
                .thenWaitUntil(() -> helper.assertTrue(!RegionGameTests.awaitingErasure(regions, parcels[1]),
                        "the parcel behind it is still waiting"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    force(level(helper, parcels[1]), parcels[1], false);
                    helper.assertTrue(RegionGameTests.awaitingErasure(regions, parcels[0]), "given again without being emptied");
                    check.run("space check");
                    helper.assertTrue(check.said.stream().filter(line -> line.contains(parcels[0].id().toString())
                            && line.contains(Stubborn.WHY)).count() == 1, "the check: " + check.said);
                    force(level(helper, parcels[0]), first(parcels[0]), true);
                }))
                // Posés depuis dans un morceau que le vidage avait déjà passé.
                .thenWaitUntil(() -> helper.assertTrue(level(helper, parcels[0])
                        .areEntitiesLoaded(new ChunkPos(first(parcels[0])).toLong()), "not read yet"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    ServerLevel space = level(helper, parcels[0]);
                    space.setBlockAndUpdate(first(parcels[0]), Blocks.GOLD_BLOCK.defaultBlockState());
                    late[0] = stand(space, first(parcels[0]).above());
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(1));
                }))
                .thenWaitUntil(() -> helper.assertTrue(stubborn[0].asked >= 3, "tried " + stubborn[0].asked + " time(s)"))
                .thenExecute(() -> {
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    int said = logs.said(parcels[0].id().toString());
                    helper.assertTrue(said == 1, "the log said it " + said + " time(s) for " + stubborn[0].asked + " tries");
                })
                .thenIdle(40)
                .thenExecute(() -> tries[0] = stubborn[0].asked)
                .thenIdle(100)
                .thenExecute(() -> {
                    helper.assertTrue(stubborn[0].asked == tries[0], "tried again, though eraseRetrySeconds is 0");
                    stubborn[0].goes = true;
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(1));
                })
                .thenWaitUntil(() -> helper.assertTrue(!RegionGameTests.awaitingErasure(regions, parcels[0]),
                        "not emptied once the entity lets go"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    logs.close();
                    Settings.reset();
                    ServerLevel space = level(helper, parcels[0]);
                    force(space, parcels[0], false);
                    force(space, first(parcels[0]), false);
                    helper.assertTrue(stubborn[0].isRemoved(), "the entity survived");
                    helper.assertTrue(space.getBlockState(first(parcels[0])).isAir(),
                            "a block put in the first chunk of a parcel set aside survived");
                    helper.assertTrue(late[0].getRemovalReason() == Entity.RemovalReason.DISCARDED,
                            "an entity come in the first chunk of a parcel set aside survived: " + late[0].getRemovalReason());
                    check.said.clear();
                    check.run("space check");
                    helper.assertTrue(check.said.stream().noneMatch(line -> line.contains(parcels[0].id().toString())),
                            "still in the check: " + check.said);
                }))
                .thenSucceed();
    }

    /** Un monde dont il ne reste qu'une parcelle mise de côté se retire : ce qu'elle porte part avec lui. */
    @GameTest(template = "empty", batch = "cell_release_removed", timeoutTicks = 6000)
    public static void aWorldWithOnlyAParcelSetAsideIsRemoved(GameTestHelper helper) {
        RegionService regions = regions(helper);
        DimensionService dimensions = SpaceApi.require(helper.getLevel().getServer()).dimensions();
        DockingGameTests.Said check = new DockingGameTests.Said(helper.getLevel().getServer(), 4);
        Region[] parcel = new Region[1];
        CompletableFuture<?>[] asked = new CompletableFuture<?>[1];
        nothingToEmpty(helper)
                .thenExecute(() -> {
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    asked[0] = dimensions.create(ASIDE_WORLD, DimensionGameTests.sky(helper), 61L);
                })
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked[0], "the creation"))
                // Celle qu'un passage précédent de cet essai y a laissée.
                .thenWaitUntil(() -> noneToEmpty(helper))
                .thenExecute(DimensionGameTests.guard(() -> {
                    DimensionGameTests.get(asked[0]);
                    parcel[0] = regions.request(HOMEBODY).inSpace(ASIDE, 1, 1).create();
                    force(level(helper, parcel[0]), parcel[0], true);
                }))
                .thenWaitUntil(() -> helper.assertTrue(loaded(level(helper, parcel[0]), parcel[0]), "not read yet"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    ServerLevel space = level(helper, parcel[0]);
                    space.addFreshEntity(new Stubborn(space, centre(parcel[0], 0)));
                    regions.remove(parcel[0].id());
                    asked[0] = dimensions.remove(ASIDE_WORLD);
                }))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked[0], "the first removal"))
                .thenExecute(DimensionGameTests.guard(() -> DimensionGameTests.refusedWith(helper, asked[0], "in_use")))
                .thenWaitUntil(DimensionGameTests.guard(() -> {
                    check.said.clear();
                    check.run("space check");
                    helper.assertTrue(check.said.stream().anyMatch(line -> line.contains(parcel[0].id().toString())),
                            "not set aside yet: " + check.said);
                }))
                .thenExecute(() -> asked[0] = dimensions.remove(ASIDE_WORLD))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked[0], "the second removal"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    Settings.reset();
                    helper.assertTrue(Boolean.TRUE.equals(DimensionGameTests.get(asked[0]))
                            && level(helper, parcel[0]) == null, "the world is still there");
                    helper.assertTrue(RegionGameTests.awaitingErasure(regions, parcel[0]), "given again without being emptied");
                    check.said.clear();
                    check.run("space check");
                    helper.assertTrue(check.said.stream().noneMatch(line -> line.contains(parcel[0].id().toString())),
                            "the check still names a parcel of a removed world: " + check.said);
                }))
                .thenSucceed();
    }

    /**
     * Le délai d'une parcelle court tant qu'elle n'avance pas, même si d'autres, plus petites, lui prennent sans cesse son tour :
     * sinon elle ne serait jamais ni vidée, ni dite.
     */
    @GameTest(template = "empty", batch = "cell_release_interrupted", timeoutTicks = 12_000)
    public static void aParcelOftenInterruptedIsSetAsideAllTheSame(GameTestHelper helper) {
        RegionService regions = regions(helper);
        DimensionService dimensions = SpaceApi.require(helper.getLevel().getServer()).dimensions();
        Logs logs = new Logs();
        Region[] large = new Region[1];
        ChunkPos[] silent = new ChunkPos[1];
        int[] waited = new int[1];
        CompletableFuture<?>[] asked = new CompletableFuture<?>[1];
        nothingToEmpty(helper)
                .thenExecute(guard(() -> asked[0] = dimensions.create(ASIDE_WORLD, DimensionGameTests.sky(helper), 60L)))
                .thenWaitUntil(guard(() -> DimensionGameTests.done(helper, asked[0], "the creation")))
                .thenWaitUntil(guard(() -> noneToEmpty(helper)))
                .thenExecute(guard(() -> {
                    DimensionGameTests.get(asked[0]);
                    large[0] = regions.request(HOMEBODY).inSpace(ASIDE, 2, 1).create();
                    silent[0] = new ChunkPos(first(large[0]));
                    force(level(helper, large[0]), first(large[0]), true);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(level(helper, large[0]).areEntitiesLoaded(silent[0].toLong()),
                        "not read yet")))
                .thenExecute(guard(() -> {
                    ServerLevel space = level(helper, large[0]);
                    space.setBlockAndUpdate(first(large[0]), Blocks.GOLD_BLOCK.defaultBlockState());
                    space.setBlockAndUpdate(centre(large[0], 0), Blocks.GOLD_BLOCK.defaultBlockState());
                    Rescue.silence(space, silent[0]);
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(5));
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    regions.remove(large[0].id());
                }))
                .thenWaitUntil(guard(() -> {
                    if (waited[0]++ % 20 == 0) {
                        regions.remove(regions.request(HOMEBODY).inSpace(ASIDE, 1, 1).create().id());
                    }
                    helper.assertTrue(waited[0] > 2000 || logs.said(large[0].id().toString()) > 0, "not set aside yet");
                }))
                .thenExecute(guard(() -> {
                    logs.close();
                    helper.assertTrue(logs.said(large[0].id().toString()) == 1, "5 seconds without a chunk, a smaller parcel "
                            + "every second: not set aside after " + waited[0] + " ticks");
                    helper.assertTrue(waited[0] > 100, "set aside after " + waited[0] + " ticks, not 5 seconds");
                    Rescue.answer(level(helper, large[0]), silent[0]);
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(1));
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(!RegionGameTests.awaitingErasure(regions, large[0]),
                        "not emptied once its entities are read")))
                .thenExecute(guard(() -> {
                    Settings.reset();
                    ServerLevel space = level(helper, large[0]);
                    helper.assertTrue(space.getBlockState(first(large[0])).isAir()
                            && space.getBlockState(centre(large[0], 0)).isAir(), "a block survived");
                    asked[0] = dimensions.remove(ASIDE_WORLD);
                }))
                .thenWaitUntil(guard(() -> DimensionGameTests.done(helper, asked[0], "the removal")))
                .thenExecute(guard(() -> DimensionGameTests.get(asked[0])))
                .thenSucceed();
    }

    /** Rouvrir un monde relance ses parcelles mises de côté, même s'il s'est fermé et rouvert sans qu'un tic passe. */
    @GameTest(template = "empty", batch = "cell_release_reopened", timeoutTicks = 6000)
    public static void aWorldClosedAndOpenedInOneTickHasItsParcelTriedAgain(GameTestHelper helper) {
        RegionService regions = regions(helper);
        DimensionService dimensions = SpaceApi.require(helper.getLevel().getServer()).dimensions();
        Logs logs = new Logs();
        Region[] parcel = new Region[1];
        ServerLevel[] before = new ServerLevel[1];
        int[] waited = new int[1];
        CompletableFuture<?>[] asked = new CompletableFuture<?>[2];
        nothingToEmpty(helper)
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    asked[0] = dimensions.create(ASIDE_WORLD, DimensionGameTests.sky(helper), 60L);
                }))
                .thenWaitUntil(guard(() -> DimensionGameTests.done(helper, asked[0], "the creation")))
                .thenWaitUntil(guard(() -> noneToEmpty(helper)))
                .thenExecute(guard(() -> {
                    before[0] = (ServerLevel) DimensionGameTests.get(asked[0]);
                    parcel[0] = regions.request(HOMEBODY).inSpace(ASIDE, 1, 1).create();
                    force(before[0], parcel[0], true);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(loaded(before[0], parcel[0]), "not read yet")))
                .thenExecute(guard(() -> {
                    before[0].addFreshEntity(new Stubborn(before[0], centre(parcel[0], 0)));
                    regions.remove(parcel[0].id());
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(logs.said(parcel[0].id().toString()) == 1,
                        "not set aside yet")))
                .thenExecute(guard(() -> {
                    asked[0] = dimensions.unload(ASIDE_WORLD);
                    asked[1] = dimensions.load(ASIDE_WORLD);
                }))
                .thenWaitUntil(guard(() -> DimensionGameTests.done(helper, asked[1], "the opening")))
                .thenExecute(guard(() -> helper.assertTrue(Boolean.TRUE.equals(DimensionGameTests.get(asked[0]))
                        && level(helper, parcel[0]) != null && level(helper, parcel[0]) != before[0], "the world was not reopened")))
                .thenWaitUntil(guard(() -> helper.assertTrue(waited[0]++ > 1000
                        || !RegionGameTests.awaitingErasure(regions, parcel[0]), "not emptied yet")))
                .thenExecute(guard(() -> {
                    logs.close();
                    Settings.reset();
                    helper.assertTrue(!RegionGameTests.awaitingErasure(regions, parcel[0]),
                            "a world reopened did not have its parcel tried again in " + waited[0] + " ticks");
                    asked[0] = dimensions.remove(ASIDE_WORLD);
                }))
                .thenWaitUntil(guard(() -> DimensionGameTests.done(helper, asked[0], "the removal")))
                .thenExecute(guard(() -> DimensionGameTests.get(asked[0])))
                .thenSucceed();
    }

    /** Entre parcelles mises de côté, celle dont l'essai est le plus ancien passe d'abord, et non la plus petite. */
    @GameTest(template = "empty", batch = "cell_release_order", timeoutTicks = 12_000)
    public static void theParcelTriedLongestAgoIsTriedFirst(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region[] parcels = new Region[2];
        Stubborn[] stubborn = new Stubborn[2];
        List<Stubborn> order = new ArrayList<>();
        nothingToEmpty(helper)
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    for (int i = 0; i < 2; i++) {
                        parcels[i] = regions.request(HOMEBODY).inSpace(CELLS, 2 - i, 1).create();
                        force(level(helper, parcels[i]), first(parcels[i]), true);
                    }
                }))
                .thenWaitUntil(guard(() -> {
                    for (Region parcel : parcels) {
                        helper.assertTrue(level(helper, parcel).areEntitiesLoaded(new ChunkPos(first(parcel)).toLong()),
                                "not read yet");
                    }
                }))
                .thenExecute(guard(() -> {
                    for (int i = 0; i < 2; i++) {
                        ServerLevel space = level(helper, parcels[i]);
                        stubborn[i] = new Stubborn(space, first(parcels[i]));
                        stubborn[i].order = order;
                        space.addFreshEntity(stubborn[i]);
                    }
                    regions.remove(parcels[0].id());
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(stubborn[0].asked == 1, "the large one was not tried yet")))
                .thenExecute(guard(() -> regions.remove(parcels[1].id())))
                .thenWaitUntil(guard(() -> helper.assertTrue(stubborn[1].asked == 1, "the small one was not tried yet")))
                // Le temps que toutes deux soient à retenter au même tic.
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    order.clear();
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(1));
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(order.contains(stubborn[0]) && order.contains(stubborn[1]),
                        "not tried again yet")))
                .thenExecute(guard(() -> {
                    for (Stubborn entity : stubborn) {
                        entity.goes = true;
                    }
                    helper.assertTrue(order.get(0) == stubborn[0], "the small parcel, tried last, was tried again first");
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(!RegionGameTests.awaitingErasure(regions, parcels[0])
                        && !RegionGameTests.awaitingErasure(regions, parcels[1]), "not emptied once the entities let go")))
                .thenExecute(guard(() -> {
                    Settings.reset();
                    for (Region parcel : parcels) {
                        force(level(helper, parcel), first(parcel), false);
                    }
                }))
                .thenSucceed();
    }

    /**
     * Attend que tout ce que les autres essais ont rendu soit vidé : une parcelle mise de côté ne se retente que si aucune autre
     * n'attend.
     */
    static GameTestSequence nothingToEmpty(GameTestHelper helper) {
        Settings.reset();
        Settings.hold(SpaceConfig.ERASE_NANOS_PER_TICK, Integer.valueOf(50_000_000));
        return helper.startSequence()
                .thenWaitUntil(() -> noneToEmpty(helper))
                .thenExecute(() -> Settings.release(SpaceConfig.ERASE_NANOS_PER_TICK));
    }

    static void noneToEmpty(GameTestHelper helper) {
        String report = DimensionGameTests.erasureReport(SpaceApi.require(helper.getLevel().getServer()));
        helper.assertTrue(!report.contains("world loaded, not started") && !report.contains("world loaded, at chunk"),
                "other tests left parcels to empty: " + report);
    }

    static void force(ServerLevel level, Region region, boolean forced) {
        force(level, centre(region, 0), forced);
    }

    static void force(ServerLevel level, BlockPos block, boolean forced) {
        ChunkPos at = new ChunkPos(block);
        level.setChunkForced(at.x, at.z, forced);
    }

    /** Une place du premier morceau de la parcelle, celui par lequel le vidage commence. */
    static BlockPos first(Region region) {
        return new BlockPos(region.boxes().get(0).minX(), 120, region.boxes().get(0).minZ());
    }

    static ArmorStand stand(ServerLevel level, BlockPos at) {
        ArmorStand stand = new ArmorStand(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        stand.setNoGravity(true);
        level.addFreshEntity(stand);
        return stand;
    }

    static boolean loaded(ServerLevel level, Region region) {
        return level.areEntitiesLoaded(new ChunkPos(centre(region, 0)).toLong());
    }

    /** L'entité d'un mod en panne : la retirer lève, jusqu'à ce qu'on l'en libère. */
    private static final class Stubborn extends ArmorStand {
        private static final String WHY = "this entity will not go";
        private boolean goes;
        private int asked;
        /** Reçoit cette entité chaque fois qu'on veut la retirer. */
        private List<Stubborn> order = new ArrayList<>();

        private Stubborn(ServerLevel level, BlockPos at) {
            super(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            setNoGravity(true);
        }

        @Override
        public void remove(RemovalReason reason) {
            asked++;
            order.add(this);
            if (!goes) {
                throw new IllegalStateException(WHY);
            }
            super.remove(reason);
        }
    }
}
