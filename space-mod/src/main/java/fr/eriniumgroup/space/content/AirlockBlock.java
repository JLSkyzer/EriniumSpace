package fr.eriniumgroup.space.content;

import fr.eriniumgroup.space.server.SpaceServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Le sas : sortir de la navette, à quai ou sur l'astre qu'elle survole. */
public final class AirlockBlock extends Block {
    AirlockBlock(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
            BlockHitResult hit) {
        if (player instanceof ServerPlayer who && !(who instanceof FakePlayer) && SpaceServer.get() != null) {
            SpaceServer.guard("airlock", () -> SpaceServer.get().shuttles().airlockUsed(who));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
