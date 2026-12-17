package fr.eriniumgroup.space.content;

import fr.eriniumgroup.space.server.SpaceServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Le pas de tir : embarquer dans sa navette, ou l'appeler. */
public final class LaunchPadBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 8, 16);

    LaunchPadBlock(Properties properties) {
        super(properties);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
            BlockHitResult hit) {
        if (level instanceof ServerLevel world && player instanceof ServerPlayer who && !(who instanceof FakePlayer) && SpaceServer.get() != null) {
            SpaceServer.guard("launch pad", () -> SpaceServer.get().shuttles().padUsed(who, world, pos));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
