package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.BlockGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Raison : pour juger un {@code setBlock} d'un bloc de mod (tick programmé ou aléatoire), il faut savoir d'où il part. */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class GuardBlockStateMixin {
    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterScheduled(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo info) {
        BlockGuard.enter(level, pos);
    }

    @Inject(method = "tick", at = @At("RETURN"), require = 0)
    private void eriniumspace$leaveScheduled(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo info) {
        BlockGuard.leave(level);
    }

    @Inject(method = "randomTick", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterRandom(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo info) {
        BlockGuard.enter(level, pos);
    }

    @Inject(method = "randomTick", at = @At("RETURN"), require = 0)
    private void eriniumspace$leaveRandom(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo info) {
        BlockGuard.leave(level);
    }
}
