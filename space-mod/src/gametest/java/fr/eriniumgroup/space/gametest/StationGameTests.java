package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.stations.Parcels;
import fr.eriniumgroup.space.core.stations.Station;
import fr.eriniumgroup.space.server.Definitions;
import fr.eriniumgroup.space.server.SpaceDimension;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.server.RegionProtection;
import fr.eriniumgroup.space.server.Stations;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class StationGameTests {

    private static Station newStation(GameTestHelper helper, UUID owner) {
        Body home = Definitions.universe().body(Id.parse("eriniumspace:home")).orElse(null);
        helper.assertTrue(home != null, "the example planet is missing");
        return SpaceServer.get().stations().create(owner, "gt " + owner.toString().substring(0, 8), Anchor.lowOrbit(home, 0.7));
    }

    private static boolean breaks(ServerLevel level, BlockPos pos, Player player) {
        BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player);
        MinecraftForge.EVENT_BUS.post(event);
        return !event.isCanceled();
    }

    @GameTest(template = "empty")
    public static void onlyMembersBuildAndNeverOnTheDock(GameTestHelper helper) {
        Player owner = TestPlayers.connected(helper);
        Station station = newStation(helper, owner.getUUID());
        ServerLevel space = helper.getLevel().getServer().getLevel(SpaceDimension.KEY);
        BlockPos dock = Stations.dock(station.parcel());
        helper.assertTrue(space.getBlockState(dock).is(Blocks.SMOOTH_STONE), "no dock was built");
        BlockPos free = dock.offset(10, 0, 0);
        helper.assertTrue(RegionProtection.mayModify(owner, space, free), "the owner cannot build");
        helper.assertTrue(breaks(space, free, owner), "the owner's break was refused");
        helper.assertTrue(!breaks(space, dock, owner), "the dock could be broken");
        helper.assertTrue(!RegionProtection.mayModify(owner, space, dock.offset(Parcels.SIZE / 2, 0, 0)),
                "built outside the parcel");
        helper.assertTrue(!RegionProtection.mayModify(owner, space, dock.offset(Parcels.SPACING, 0, 10)),
                "built in someone else's cell");

        Player stranger = TestPlayers.connected(helper);
        if (!stranger.getUUID().equals(owner.getUUID())) {
            helper.assertTrue(!breaks(space, free, stranger), "a stranger could break a block");
            SpaceServer.get().stations().registry().invite(station.id(), stranger.getUUID());
            helper.assertTrue(breaks(space, free, stranger), "a guest could not break a block");
        }
        SpaceServer.get().stations().delete(station);
        helper.getLevel().getServer().getPlayerList().remove((ServerPlayer) owner);
        helper.getLevel().getServer().getPlayerList().remove((ServerPlayer) stranger);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void restorePutsBlocksBackWithoutItems(GameTestHelper helper) {
        Station station = newStation(helper, UUID.randomUUID());
        ServerLevel space = helper.getLevel().getServer().getLevel(SpaceDimension.KEY);
        BlockPos base = Stations.dock(station.parcel()).offset(12, 1, 0);
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST);
        space.setBlockAndUpdate(base, stairs);
        space.setBlockAndUpdate(base.east(), Blocks.CHEST.defaultBlockState());
        ChestBlockEntity chest = (ChestBlockEntity) space.getBlockEntity(base.east());
        chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
        chest.setCustomName(net.minecraft.network.chat.Component.literal("kept name"));
        space.setBlockAndUpdate(base.south(), Blocks.GOLD_BLOCK.defaultBlockState());
        // Enregistrer le chunk déclenche la copie ; l'écriture suit sur un autre fil.
        space.save(null, true, false);
        helper.runAfterDelay(40, () -> {
            space.getChunk(base.getX() >> 4, base.getZ() >> 4, ChunkStatus.FULL);
            space.setBlockAndUpdate(base, Blocks.AIR.defaultBlockState());
            space.removeBlockEntity(base.east());
            space.setBlockAndUpdate(base.east(), Blocks.AIR.defaultBlockState());
            space.setBlockAndUpdate(base.south(), Blocks.DIRT.defaultBlockState());
            Stations.Restore result = SpaceServer.get().stations().restore(station,
                    SpaceServer.get().simulation().mirror());
            helper.assertTrue(result.problems().isEmpty(), "problems: " + result.problems());
            helper.assertTrue(space.getBlockState(base) == stairs, "the stairs did not come back as they were");
            helper.assertTrue(space.getBlockState(base.south()).is(Blocks.DIRT), "another block was overwritten");
            ChestBlockEntity restored = (ChestBlockEntity) space.getBlockEntity(base.east());
            helper.assertTrue(restored != null && restored.isEmpty(), "the chest came back with its items");
            helper.assertTrue("kept name".equals(restored.getDisplayName().getString()), "the chest lost its data");
            SpaceServer.get().stations().delete(station);
            helper.succeed();
        });
    }
}
