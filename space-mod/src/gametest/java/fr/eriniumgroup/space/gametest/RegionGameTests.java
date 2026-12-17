package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.RegionCreateEvent;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.server.RegionProtection;
import java.lang.reflect.Method;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les régions par leur service public : parcelles, boîtes, chevauchement, protection et rappel. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class RegionGameTests {
    static final Id PLAIN = new Id(EriniumSpace.ID, "test_region");
    static final Id BROKEN = new Id(EriniumSpace.ID, "test_broken_region");
    static final Id CLOSED = new Id(EriniumSpace.ID, "test_closed_region");
    /** Déclaré par les données d'essai, dans la dimension spatiale. */
    private static final Id CELLS = new Id(EriniumSpace.ID, "test");

    static RegionType type(Id id) {
        return new RegionType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public boolean mayModify(ServerPlayer player, Region region, Access access) {
                if (id.equals(BROKEN)) {
                    throw new IllegalStateException("broken on purpose");
                }
                return RegionType.super.mayModify(player, region, access);
            }

            @Override
            public boolean confines(ServerPlayer player, Region region) {
                return id.equals(CLOSED);
            }
        };
    }

    private static RegionService regions(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer()).regions();
    }

    private static ServerLevel level(GameTestHelper helper, Id dimension) {
        return helper.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path())));
    }

    private static BlockPos centre(Region region) {
        Box box = region.boxes().get(0);
        return new BlockPos((box.minX() + box.maxX()) / 2, 100, (box.minZ() + box.maxZ()) / 2);
    }

    private static boolean overlaps(Box a, Box b) {
        return a.minX() <= b.maxX() && b.minX() <= a.maxX() && a.minZ() <= b.maxZ() && b.minZ() <= a.maxZ()
                && a.minY() <= b.maxY() && b.minY() <= a.maxY();
    }

    @GameTest(template = "empty", batch = "regions")
    public static void regionsOfDifferentSizesNeverOverlap(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region small = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        Region wide = regions.request(PLAIN).inSpace(CELLS, 3, 2).create();
        Box a = small.boxes().get(0);
        Box b = wide.boxes().get(0);
        helper.assertTrue(!overlaps(a, b), "they overlap: " + a + " and " + b);
        helper.assertTrue(b.maxX() - b.minX() > a.maxX() - a.minX(), "the wide one is not wider");
        ServerLevel space = level(helper, small.dimension());
        helper.assertTrue(regions.at(space, centre(wide)).map(Region::id).equals(java.util.Optional.of(wide.id())),
                "the region is not found where it is");
        regions.remove(small.id());
        regions.remove(wide.id());
        helper.assertTrue(regions.get(small.id()).isEmpty(), "still there");
        // Une parcelle pas encore vidée ne va à personne.
        Region next = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        for (Box freed : List.of(a, b)) {
            helper.assertTrue(!overlaps(freed, next.boxes().get(0)),
                    "a region was given cells still waiting to be emptied");
        }
        regions.remove(next.id());
        helper.succeed();
    }

    /** Les parcelles rendues sont vidées, sauf ce qu'une autre région couvre depuis. */
    @GameTest(template = "empty", batch = "regions_erase", timeoutTicks = 2000)
    public static void freedCellsAreEmptied(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region gone = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, gone.dimension());
        BlockPos left = centre(gone);
        BlockPos covered = left.offset(40, 0, 0);
        space.getChunkAt(left);
        space.getChunkAt(covered);
        space.setBlockAndUpdate(left, Blocks.GOLD_BLOCK.defaultBlockState());
        space.setBlockAndUpdate(covered, Blocks.GOLD_BLOCK.defaultBlockState());
        regions.remove(gone.id());
        Region keeper = regions.request(PLAIN).at(gone.dimension(), List.of(new Box(covered.getX(), covered.getY(),
                covered.getZ(), covered.getX(), covered.getY(), covered.getZ()))).create();
        helper.succeedWhen(() -> {
            helper.assertTrue(space.getBlockState(left).isAir(), "not emptied yet");
            helper.assertTrue(space.getBlockState(covered).is(Blocks.GOLD_BLOCK), "another region lost a block");
            regions.remove(keeper.id());
        });
    }

    /** Un morceau déjà sorti de la mémoire, même pas encore écrit sur le disque, est vidé lui aussi. */
    @GameTest(template = "empty", batch = "regions_erase", timeoutTicks = 6000)
    public static void freedCellsAreEmptiedOnceUnloaded(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region gone = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, gone.dimension());
        BlockPos left = centre(gone).offset(0, 0, 64);
        space.getChunkAt(left);
        space.setBlockAndUpdate(left, Blocks.GOLD_BLOCK.defaultBlockState());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        space.getChunkSource().getChunkNow(left.getX() >> 4, left.getZ() >> 4) == null,
                        "still loaded"))
                .thenExecute(() -> regions.remove(gone.id()))
                // Rien ne doit la recharger avant la fin du vidage : on attend sans la lire.
                .thenWaitUntil(() -> helper.assertTrue(!awaitingErasure(regions, gone), "still waiting to be emptied"))
                .thenExecute(() -> helper.assertTrue(space.getBlockState(left).isAir(), "the block survived"))
                .thenSucceed();
    }

    private static boolean awaitingErasure(RegionService regions, Region gone) {
        try {
            Method method = regions.getClass().getDeclaredMethod("awaitingErasure", Id.class, Box.class);
            method.setAccessible(true);
            return (boolean) method.invoke(regions, gone.dimension(), gone.boxes().get(0));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Une boîte posée dans l'Overworld est protégée ; qui n'en est pas propriétaire n'y touche pas. */
    @GameTest(template = "empty", batch = "regions")
    public static void aBoxInTheOverworldIsProtected(GameTestHelper helper) {
        RegionService regions = regions(helper);
        ServerLevel world = helper.getLevel();
        BlockPos inside = helper.absolutePos(new BlockPos(1, 1, 1));
        ServerPlayer owner = TestPlayers.connected(helper);
        ServerPlayer stranger = TestPlayers.connected(helper);
        Box box = new Box(inside.getX(), inside.getY(), inside.getZ(), inside.getX() + 1, inside.getY() + 1,
                inside.getZ() + 1);
        Id dimension = new Id("minecraft", "overworld");
        Region region = regions.request(PLAIN).at(dimension, List.of(box)).owner(Owner.player(owner.getUUID()))
                .create();
        helper.assertTrue(RegionProtection.mayModify(owner, world, inside), "the owner is refused");
        helper.assertTrue(!RegionProtection.mayModify(stranger, world, inside), "a stranger may build");
        helper.assertTrue(RegionProtection.mayModify(stranger, world, inside.offset(8, 0, 0)), "refused outside");
        BlockEvent.BreakEvent broke = new BlockEvent.BreakEvent(world, inside, world.getBlockState(inside), stranger);
        MinecraftForge.EVENT_BUS.post(broke);
        helper.assertTrue(broke.isCanceled(), "the stranger's break went through");

        String refused = "";
        try {
            regions.request(PLAIN).at(dimension, List.of(box)).create();
        } catch (SpaceRefusedException e) {
            refused = e.reason().path();
        }
        helper.assertTrue(refused.equals("overlap"), "an overlapping region was accepted: " + refused);
        regions.remove(region.id());

        Region broken = regions.request(BROKEN).at(dimension, List.of(box)).owner(Owner.player(owner.getUUID()))
                .create();
        helper.assertTrue(!RegionProtection.mayModify(owner, world, inside), "a failing rule let the owner through");
        regions.remove(broken.id());
        leave(helper, owner, stranger);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "regions")
    public static void aCancelledRegionTakesNoCell(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Box[] asked = new Box[1];
        Consumer<RegionCreateEvent> cancel = event -> {
            if (event.region().name().fallback().equals("gt cancel")) {
                asked[0] = event.region().boxes().get(0);
                event.setCanceled(true);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(cancel);
        int before = regions.all().size();
        String refused = "";
        try {
            regions.request(PLAIN).inSpace(CELLS, 2, 1).name(Label.literal("gt cancel")).create();
        } catch (SpaceRefusedException e) {
            refused = e.reason().path();
        } finally {
            MinecraftForge.EVENT_BUS.unregister(cancel);
        }
        helper.assertTrue(refused.equals("cancelled"), "not refused: " + refused);
        helper.assertTrue(regions.all().size() == before, "a region was created all the same");
        Region next = regions.request(PLAIN).inSpace(CELLS, 2, 1).create();
        helper.assertTrue(next.boxes().get(0).equals(asked[0]), "the cancelled request kept its cell");
        regions.remove(next.id());
        helper.succeed();
    }

    /** Arrivé par téléportation hors de toute région, on y reste ; seule une région qui retient rappelle. */
    @GameTest(template = "empty", batch = "regions_recall", timeoutTicks = 200)
    public static void onlyAConfiningRegionCallsBack(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region open = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        Region closed = regions.request(CLOSED).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, open.dimension());
        ServerPlayer free = TestPlayers.connected(helper);
        ServerPlayer held = TestPlayers.connected(helper);
        teleport(free, space, centre(open));
        teleport(held, space, centre(closed));
        BlockPos beyond = centre(open).offset(700, 0, 0);
        BlockPos outside = centre(closed).offset(0, 0, 700);
        helper.runAfterDelay(20, () -> {
            teleport(free, space, beyond);
            teleport(held, space, outside);
        });
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(free.level() == space && Math.abs(free.getBlockX() - beyond.getX()) <= 1,
                    "a player outside an open region was moved to " + free.blockPosition());
            helper.assertTrue(held.level() == space && Math.abs(held.getBlockZ() - centre(closed).getZ()) <= 1,
                    "the confined player was not called back: " + held.blockPosition());
            regions.remove(open.id());
            regions.remove(closed.id());
            leave(helper, free, held);
            helper.succeed();
        });
    }

    private static void teleport(ServerPlayer player, ServerLevel level, BlockPos to) {
        level.getChunkAt(to);
        player.teleportTo(level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 0, 0);
    }

    private static void leave(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }
}
