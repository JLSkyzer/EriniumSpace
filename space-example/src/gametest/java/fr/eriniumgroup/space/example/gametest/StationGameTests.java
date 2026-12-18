package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RestoreReport;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.server.Stations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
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

@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class StationGameTests {

    private static Region newStation(GameTestHelper helper, ServerPlayer owner) {
        Body home = Trips.space(helper).universe().body(Ids.id("home")).orElse(null);
        helper.assertTrue(home != null, "the example planet is missing");
        return Stations.create(owner, "gt " + owner.getUUID().toString().substring(0, 8), home);
    }

    private static boolean breaks(ServerLevel level, BlockPos pos, Player player) {
        BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player);
        MinecraftForge.EVENT_BUS.post(event);
        return !event.isCanceled();
    }

    @GameTest(template = "empty")
    public static void onlyMembersBuildAndNeverOnTheDock(GameTestHelper helper) {
        ServerPlayer owner = TestPlayers.connected(helper);
        Region station = newStation(helper, owner);
        ServerLevel space = helper.getLevel().getServer().getLevel(Ids.SPACE_LEVEL);
        BlockPos dock = Stations.dock(station);
        helper.assertTrue(space.getBlockState(dock).is(Blocks.SMOOTH_STONE), "no dock was built");
        BlockPos free = dock.offset(10, 0, 0);
        helper.assertTrue(breaks(space, free, owner), "the owner cannot build");
        helper.assertTrue(!breaks(space, dock, owner), "the dock could be broken");
        helper.assertTrue(!breaks(space, dock.offset(Ids.CELL_SIZE / 2, 0, 0), owner), "built outside the parcel");
        // La parcelle voisine n'est ni vide ni à personne : un événement de l'espace y pose un site à miner (épave,
        // astéroïde) que tous peuvent entamer, et l'essai y a échoué par intermittence. On choisit donc ce qu'on sait :
        // la station d'un autre, et une parcelle où aucune région n'est.
        ServerPlayer other = TestPlayers.connected(helper);
        Region theirs = newStation(helper, other);
        helper.assertTrue(!breaks(space, Stations.dock(theirs).offset(10, 0, 0), owner),
                "built in someone else's station");
        helper.assertTrue(breaks(space, Stations.dock(theirs).offset(10, 0, 0), other), "the other owner cannot build");
        BlockPos empty = null;
        for (int cell = 2; cell < 40 && empty == null; cell++) {
            BlockPos candidate = dock.offset(4096 * cell, 0, 10);
            if (Trips.space(helper).regions().allAt(space, candidate).isEmpty()) {
                empty = candidate;
            }
        }
        helper.assertTrue(empty != null, "every cell nearby is taken");
        helper.assertTrue(!breaks(space, empty, owner), "built where nothing is claimed: " + empty);
        Stations.delete(helper.getLevel().getServer(), theirs);
        helper.getLevel().getServer().getPlayerList().remove(other);

        ServerPlayer stranger = TestPlayers.connected(helper);
        helper.assertTrue(!breaks(space, free, stranger), "a stranger could break a block");
        Stations.invite(helper.getLevel().getServer(), station, stranger.getUUID(), true);
        helper.assertTrue(breaks(space, free, stranger), "a guest could not break a block");
        Stations.delete(helper.getLevel().getServer(), station);
        helper.getLevel().getServer().getPlayerList().remove(owner);
        helper.getLevel().getServer().getPlayerList().remove(stranger);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void restorePutsBlocksBackWithoutItems(GameTestHelper helper) {
        ServerPlayer owner = TestPlayers.connected(helper);
        Region station = newStation(helper, owner);
        helper.getLevel().getServer().getPlayerList().remove(owner);
        ServerLevel space = helper.getLevel().getServer().getLevel(Ids.SPACE_LEVEL);
        BlockPos base = Stations.dock(station).offset(12, 1, 0);
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST);
        space.setBlockAndUpdate(base, stairs);
        space.setBlockAndUpdate(base.east(), Blocks.CHEST.defaultBlockState());
        ChestBlockEntity chest = (ChestBlockEntity) space.getBlockEntity(base.east());
        chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
        chest.setCustomName(Component.literal("kept name"));
        space.setBlockAndUpdate(base.south(), Blocks.GOLD_BLOCK.defaultBlockState());
        // Enregistrer le chunk déclenche la copie ; l'écriture suit sur un autre fil.
        space.save(null, true, false);
        helper.runAfterDelay(40, () -> {
            space.getChunk(base.getX() >> 4, base.getZ() >> 4, ChunkStatus.FULL);
            space.setBlockAndUpdate(base, Blocks.AIR.defaultBlockState());
            space.removeBlockEntity(base.east());
            space.setBlockAndUpdate(base.east(), Blocks.AIR.defaultBlockState());
            space.setBlockAndUpdate(base.south(), Blocks.DIRT.defaultBlockState());
            RestoreReport result = Trips.space(helper).regions().restore(station.id(), null);
            helper.assertTrue(result.problems().isEmpty(), "problems: " + result.problems());
            helper.assertTrue(space.getBlockState(base) == stairs, "the stairs did not come back as they were");
            helper.assertTrue(space.getBlockState(base.south()).is(Blocks.DIRT), "another block was overwritten");
            ChestBlockEntity restored = (ChestBlockEntity) space.getBlockEntity(base.east());
            helper.assertTrue(restored != null && restored.isEmpty(), "the chest came back with its items");
            helper.assertTrue("kept name".equals(restored.getDisplayName().getString()), "the chest lost its data");
            Stations.delete(helper.getLevel().getServer(), station);
            helper.succeed();
        });
    }
}
