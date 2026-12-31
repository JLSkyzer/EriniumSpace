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
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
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
        List<String> seen = new java.util.ArrayList<>();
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
                })
                .thenSucceed();
    }
}
