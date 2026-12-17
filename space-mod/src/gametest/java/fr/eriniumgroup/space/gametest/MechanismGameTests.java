package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Liquide, feu et piston au bord d'une région : ce qui part de dehors n'y entre pas, ce qui part de dedans agit. Les
 * ouvrages sont bâtis en hauteur pour ne pas toucher les essais voisins.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class MechanismGameTests {

    private static RegionService regions(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer()).regions();
    }

    /** Une région sans propriétaire entre ces deux coins. */
    private static Region region(GameTestHelper helper, BlockPos from, BlockPos to) {
        return regions(helper).request(RegionGameTests.PLAIN).at(new Id("minecraft", "overworld"),
                List.of(new Box(from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ()))).create();
    }

    private static void clear(ServerLevel world, BlockPos from, BlockPos to) {
        BlockPos.betweenClosed(from, to).forEach(pos -> world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2));
    }

    /** Une rigole de pierre le long de x, de {@code at} à {@code at + 6}. */
    private static void trough(ServerLevel world, BlockPos at) {
        BlockState stone = Blocks.STONE.defaultBlockState();
        clear(world, at.offset(-1, 0, -1), at.offset(7, 1, 1));
        for (int x = -1; x <= 7; x++) {
            world.setBlock(at.offset(x, -1, 0), stone, 2);
            world.setBlock(at.offset(x, 0, -1), stone, 2);
            world.setBlock(at.offset(x, 0, 1), stone, 2);
        }
        world.setBlock(at.offset(-1, 0, 0), stone, 2);
        world.setBlock(at.offset(7, 0, 0), stone, 2);
    }

    @GameTest(template = "empty", batch = "mechanisms", timeoutTicks = 200)
    public static void liquidsDoNotFlowIntoARegion(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos outer = helper.absolutePos(new BlockPos(0, 20, 0));
        BlockPos inner = outer.offset(0, 0, 8);
        trough(world, outer);
        trough(world, inner);
        Region border = region(helper, outer.offset(3, 0, -1), outer.offset(6, 1, 1));
        Region home = region(helper, inner.offset(3, 0, -1), inner.offset(6, 1, 1));
        world.setBlockAndUpdate(outer.offset(1, 0, 0), Blocks.WATER.defaultBlockState());
        world.setBlockAndUpdate(inner.offset(4, 0, 0), Blocks.WATER.defaultBlockState());
        helper.runAfterDelay(80, () -> {
            helper.assertTrue(!world.getFluidState(outer.offset(2, 0, 0)).isEmpty(), "the water did not flow at all");
            helper.assertTrue(world.getFluidState(outer.offset(3, 0, 0)).isEmpty(), "water entered the region");
            helper.assertTrue(!world.getFluidState(inner.offset(5, 0, 0)).isEmpty(),
                    "water stopped inside the region it started from");
            helper.assertTrue(!world.getFluidState(inner.offset(2, 0, 0)).isEmpty(), "water could not leave");
            regions(helper).remove(border.id());
            regions(helper).remove(home.id());
            clear(world, outer.offset(-1, -1, -1), outer.offset(7, 1, 1));
            clear(world, inner.offset(-1, -1, -1), inner.offset(7, 1, 1));
            helper.succeed();
        });
    }

    /** Fait brûler ce foyer autant de fois qu'il faut pour que tout ce qui peut prendre ait pris. */
    private static void burn(ServerLevel world, BlockPos fire) {
        for (int i = 0; i < 600 && world.getBlockState(fire).is(Blocks.FIRE); i++) {
            world.getBlockState(fire).tick(world, fire, world.random);
        }
    }

    /** Un foyer sur sa netherrack, des planches de part et d'autre. */
    private static void hearth(ServerLevel world, BlockPos fire) {
        clear(world, fire.offset(-2, -1, -1), fire.offset(3, 5, 1));
        world.setBlock(fire.below(), Blocks.NETHERRACK.defaultBlockState(), 2);
        world.setBlock(fire.east(), Blocks.OAK_PLANKS.defaultBlockState(), 2);
        world.setBlock(fire.west(), Blocks.OAK_PLANKS.defaultBlockState(), 2);
        world.setBlock(fire, Blocks.FIRE.defaultBlockState(), 2);
    }

    @GameTest(template = "empty", batch = "mechanisms")
    public static void fireDoesNotSpreadIntoARegion(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        world.getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(true, world.getServer());
        BlockPos outside = helper.absolutePos(new BlockPos(2, 30, 0));
        BlockPos inside = outside.offset(0, 0, 8);
        hearth(world, outside);
        hearth(world, inside);
        Region border = region(helper, outside.offset(1, -1, -1), outside.offset(3, 5, 1));
        Region home = region(helper, inside.offset(-2, -1, -1), inside.offset(3, 5, 1));
        burn(world, outside);
        burn(world, inside);
        helper.assertTrue(!world.getBlockState(outside.west()).is(Blocks.OAK_PLANKS), "the fire burnt nothing");
        helper.assertTrue(world.getBlockState(outside.east()).is(Blocks.OAK_PLANKS), "the region's planks burnt");
        helper.assertTrue(BlockPos.betweenClosedStream(outside.offset(1, -1, -1), outside.offset(3, 5, 1))
                .noneMatch(pos -> world.getBlockState(pos).is(Blocks.FIRE)), "fire started inside the region");
        helper.assertTrue(!world.getBlockState(inside.east()).is(Blocks.OAK_PLANKS),
                "a fire lit inside the region does not burn there");
        regions(helper).remove(border.id());
        regions(helper).remove(home.id());
        clear(world, outside.offset(-2, -1, -1), outside.offset(3, 5, 1));
        clear(world, inside.offset(-2, -1, -1), inside.offset(3, 5, 1));
        helper.succeed();
    }

    /** Un piston tourné vers l'est, un bloc à pousser devant lui ; la redstone posée à l'ouest le déclenche. */
    private static void push(ServerLevel world, BlockPos piston) {
        clear(world, piston.west(), piston.east(3));
        world.setBlock(piston, Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST), 2);
        world.setBlock(piston.east(), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
        world.setBlockAndUpdate(piston.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
    }

    @GameTest(template = "empty", batch = "mechanisms", timeoutTicks = 100)
    public static void pistonsDoNotPushIntoARegion(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos outside = helper.absolutePos(new BlockPos(1, 40, 0));
        BlockPos inside = outside.offset(0, 0, 8);
        Region border = region(helper, outside.east(2), outside.east(3));
        Region home = region(helper, inside.west(), inside.east(3));
        push(world, outside);
        push(world, inside);
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(world.getBlockState(outside.east(2)).isAir()
                    && world.getBlockState(outside.east()).is(Blocks.GOLD_BLOCK), "a block was pushed into the region");
            helper.assertTrue(world.getBlockState(inside.east(2)).is(Blocks.GOLD_BLOCK),
                    "a piston of the region does not work there");
            regions(helper).remove(border.id());
            regions(helper).remove(home.id());
            clear(world, outside.west(), outside.east(3));
            clear(world, inside.west(), inside.east(3));
            helper.succeed();
        });
    }
}
