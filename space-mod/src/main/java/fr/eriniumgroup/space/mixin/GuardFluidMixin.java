package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.BlockGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Raison : pour juger un {@code setBlock} d'un liquide de mod, il faut savoir d'où il coule. */
@Mixin(FluidState.class)
public abstract class GuardFluidMixin {
    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterFluid(Level level, BlockPos pos, CallbackInfo info) {
        BlockGuard.enter(level, pos);
    }

    @Inject(method = "tick", at = @At("RETURN"), require = 0)
    private void eriniumspace$leaveFluid(Level level, BlockPos pos, CallbackInfo info) {
        BlockGuard.leave(level);
    }
}
