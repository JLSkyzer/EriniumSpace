package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.RegionProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Raison : Forge n'a aucun événement pour l'écoulement d'un liquide, et aucun transformateur d'accès ne permet de s'y
 * glisser. Une région protégée serait inondée depuis son bord. {@code canSpreadTo} est le seul endroit qui connaît à la
 * fois d'où le liquide vient et où il va : refusé, le liquide s'écoule ailleurs comme devant un mur.
 */
@Mixin(FlowingFluid.class)
public abstract class FlowingFluidMixin {
    @Inject(method = "canSpreadTo", at = @At("HEAD"), cancellable = true)
    private void eriniumspace$regions(BlockGetter level, BlockPos from, BlockState fromState, Direction direction,
            BlockPos to, BlockState toState, FluidState toFluid, Fluid fluid, CallbackInfoReturnable<Boolean> answer) {
        // Un monde en cours de génération n'est pas un ServerLevel : rien à protéger.
        if (level instanceof ServerLevel world && !RegionProtection.mayFlow(world, from, to)) {
            answer.setReturnValue(false);
        }
    }
}
