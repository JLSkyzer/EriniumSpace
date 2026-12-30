package fr.eriniumgroup.space.gametest;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.decoration.ArmorStand;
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
import net.minecraft.world.phys.AABB;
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

    /**
     * Un liquide ne s'écoule que dans des chunks qui tournent, et le serveur d'essai ne s'endort pas : ses chunks arrivent
     * bien après la demande. L'eau n'est donc posée qu'une fois les deux auges dans des chunks qui tournent, et l'on
     * attend qu'elle ait coulé au lieu de compter un nombre de ticks (le flux manquait par intermittence : « the water did
     * not flow at all »).
     */
    @GameTest(template = "empty", batch = "mechanisms", timeoutTicks = 600)
    public static void liquidsDoNotFlowIntoARegion(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos outer = helper.absolutePos(new BlockPos(0, 20, 0));
        BlockPos inner = outer.offset(0, 0, 8);
        Region[] regions = new Region[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(world.isPositionEntityTicking(outer)
                        && world.isPositionEntityTicking(inner), "the chunks do not tick yet"))
                .thenExecute(() -> {
                    trough(world, outer);
                    trough(world, inner);
                    regions[0] = region(helper, outer.offset(3, 0, -1), outer.offset(6, 1, 1));
                    regions[1] = region(helper, inner.offset(3, 0, -1), inner.offset(6, 1, 1));
                    world.setBlockAndUpdate(outer.offset(1, 0, 0), Blocks.WATER.defaultBlockState());
                    world.setBlockAndUpdate(inner.offset(4, 0, 0), Blocks.WATER.defaultBlockState());
                })
                // L'eau a coulé des deux côtés : elle a eu le temps d'entrer dans la région, si elle le pouvait.
                .thenWaitUntil(() -> {
                    helper.assertTrue(!world.getFluidState(outer.offset(2, 0, 0)).isEmpty(), "the water did not flow at all");
                    helper.assertTrue(!world.getFluidState(inner.offset(2, 0, 0)).isEmpty(), "water could not leave");
                    helper.assertTrue(!world.getFluidState(inner.offset(5, 0, 0)).isEmpty(),
                            "water stopped inside the region it started from");
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(world.getFluidState(outer.offset(3, 0, 0)).isEmpty(), "water entered the region");
                    regions(helper).remove(regions[0].id());
                    regions(helper).remove(regions[1].id());
                    clear(world, outer.offset(-1, -1, -1), outer.offset(7, 1, 1));
                    clear(world, inner.offset(-1, -1, -1), inner.offset(7, 1, 1));
                })
                .thenSucceed();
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

    /** Un distributeur et un dropper dehors ne versent rien dedans ; dedans, ils servent. */
    @GameTest(template = "empty", batch = "mechanisms", timeoutTicks = 100)
    public static void dispensersDoNotPourIntoARegion(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos outside = helper.absolutePos(new BlockPos(1, 50, 0));
        BlockPos inside = outside.offset(0, 0, 8);
        BlockPos dropper = outside.above(3);
        for (BlockPos at : List.of(outside, inside)) {
            clear(world, at.offset(-1, -1, -1), at.offset(3, 4, 1));
            world.setBlock(at.east().below(), Blocks.STONE.defaultBlockState(), 2);
            load(world, at, Blocks.DISPENSER, new ItemStack(Items.WATER_BUCKET));
        }
        load(world, dropper, Blocks.DROPPER, new ItemStack(Items.DIRT));
        world.setBlock(dropper.east(), Blocks.CHEST.defaultBlockState(), 2);
        Region border = region(helper, outside.east(), outside.offset(2, 4, 0));
        Region home = region(helper, inside, inside.east(2));
        for (BlockPos at : List.of(outside, inside, dropper)) {
            world.getBlockState(at).tick(world, at, world.random);
        }
        helper.assertTrue(world.getFluidState(outside.east()).isEmpty(), "a dispenser poured into the region");
        helper.assertTrue(((ChestBlockEntity) world.getBlockEntity(dropper.east())).isEmpty(),
                "a dropper filled a chest of the region");
        helper.assertTrue(!world.getFluidState(inside.east()).isEmpty(),
                "the region's own dispenser does nothing");
        regions(helper).remove(border.id());
        regions(helper).remove(home.id());
        for (BlockPos at : List.of(outside, inside)) {
            clear(world, at.offset(-1, -1, -1), at.offset(3, 4, 1));
        }
        helper.succeed();
    }

    private static void load(ServerLevel world, BlockPos at, Block machine, ItemStack stack) {
        world.setBlock(at, machine.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST), 2);
        ((DispenserBlockEntity) world.getBlockEntity(at)).setItem(0, stack);
    }

    /** Du sable lâché au-dessus d'une région n'y entre pas ; lâché dedans, il tombe. */
    @GameTest(template = "empty", batch = "mechanisms", timeoutTicks = 200)
    public static void sandDoesNotFallIntoARegion(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos outside = helper.absolutePos(new BlockPos(1, 60, 2));
        BlockPos inside = outside.offset(0, 0, 8);
        for (BlockPos at : List.of(outside, inside)) {
            clear(world, at.offset(-1, -1, -1), at.offset(1, 6, 1));
            world.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2);
        }
        Region border = region(helper, outside, outside);
        Region home = region(helper, inside, inside.above(6));
        world.setBlockAndUpdate(outside.above(4), Blocks.SAND.defaultBlockState());
        world.setBlockAndUpdate(inside.above(4), Blocks.SAND.defaultBlockState());
        helper.runAfterDelay(60, () -> {
            helper.assertTrue(!world.getBlockState(outside).is(Blocks.SAND), "sand fell into the region");
            helper.assertTrue(world.getBlockState(inside).is(Blocks.SAND), "sand of the region does not fall there");
            regions(helper).remove(border.id());
            regions(helper).remove(home.id());
            for (BlockPos at : List.of(outside, inside)) {
                clear(world, at.offset(-1, -1, -1), at.offset(1, 6, 1));
            }
            helper.succeed();
        });
    }

    /** Une explosion dehors ne casse pas non plus les entités d'une région. */
    @GameTest(template = "empty", batch = "mechanisms_blast")
    public static void anExplosionSparesTheEntitiesOfARegion(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos centre = helper.absolutePos(new BlockPos(1, 70, 1));
        clear(world, centre.offset(-3, -1, -1), centre.offset(3, 1, 1));
        Region home = region(helper, centre.offset(1, -1, -1), centre.offset(3, 1, 1));
        ArmorStand spared = stand(world, centre.east(2));
        ArmorStand broken = stand(world, centre.west(2));
        world.explode(null, centre.getX() + 0.5, centre.getY() + 0.5, centre.getZ() + 0.5, 3,
                Level.ExplosionInteraction.NONE);
        helper.assertTrue(broken.isRemoved(), "the explosion broke nothing outside");
        boolean survived = !spared.isRemoved();
        spared.discard();
        regions(helper).remove(home.id());
        helper.assertTrue(survived, "an armor stand of the region was broken from outside");
        helper.succeed();
    }

    /**
     * Un bateau posé avec la chute d'un bateau qui atterrit se brise dehors, pas dans une région : la chute le brise sans
     * passer par les dégâts.
     */
    @GameTest(template = "empty", batch = "mechanisms_boat", timeoutTicks = 100)
    public static void aFallDoesNotBreakABoatOfARegion(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos outside = helper.absolutePos(new BlockPos(1, 80, 2));
        BlockPos inside = outside.offset(8, 0, 0);
        for (BlockPos at : List.of(outside, inside)) {
            clear(world, at.offset(-2, -1, -2), at.offset(2, 2, 2));
            for (BlockPos floor : BlockPos.betweenClosed(at.offset(-2, -1, -2), at.offset(2, -1, 2))) {
                world.setBlock(floor, Blocks.STONE.defaultBlockState(), 2);
            }
        }
        Region home = regions(helper).request(ProtectionRulesGameTests.PEACE).at(new Id("minecraft", "overworld"),
                List.of(new Box(inside.getX() - 2, inside.getY() - 1, inside.getZ() - 2, inside.getX() + 2,
                        inside.getY() + 2, inside.getZ() + 2))).create();
        Boat broken = boat(world, outside);
        Boat spared = boat(world, inside);
        helper.startSequence()
                // Le temps que les bateaux sachent qu'ils sont posés à terre.
                .thenIdle(5)
                .thenExecute(() -> {
                    broken.fallDistance = 10;
                    spared.fallDistance = 10;
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    boolean wrecked = broken.isRemoved();
                    boolean survived = !spared.isRemoved();
                    broken.discard();
                    spared.discard();
                    regions(helper).remove(home.id());
                    for (BlockPos at : List.of(outside, inside)) {
                        world.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(4)).forEach(Entity::discard);
                        clear(world, at.offset(-2, -1, -2), at.offset(2, 2, 2));
                    }
                    helper.assertTrue(wrecked, "the fall broke nothing outside");
                    helper.assertTrue(survived, "a boat of the region was broken by its fall");
                })
                .thenSucceed();
    }

    private static Boat boat(ServerLevel world, BlockPos at) {
        Boat boat = new Boat(world, at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        world.addFreshEntity(boat);
        return boat;
    }

    private static ArmorStand stand(ServerLevel world, BlockPos at) {
        ArmorStand stand = new ArmorStand(world, at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        stand.setNoGravity(true);
        world.addFreshEntity(stand);
        return stand;
    }
}
