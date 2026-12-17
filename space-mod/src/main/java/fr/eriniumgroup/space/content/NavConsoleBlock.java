package fr.eriniumgroup.space.content;

import fr.eriniumgroup.space.server.SpaceServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;

/** La console de navigation de la cabine : ouvre la carte. */
public final class NavConsoleBlock extends HorizontalDirectionalBlock {
    NavConsoleBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
            BlockHitResult hit) {
        if (player instanceof ServerPlayer who && !(who instanceof FakePlayer) && SpaceServer.get() != null) {
            SpaceServer.guard("console", () -> SpaceServer.get().shuttles().consoleUsed(who));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
