package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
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
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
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
    private static final Id CELLS = new Id(EriniumSpace.ID, "test");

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

    private static RegionService regions(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer()).regions();
    }

    private static ServerLevel level(GameTestHelper helper, Region region) {
        return helper.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(region.dimension().namespace(), region.dimension().path())));
    }

    private static BlockPos centre(Region region, int up) {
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
}
