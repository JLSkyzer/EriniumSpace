package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.RegionProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raison : Forge n'a aucun événement pour ce que fait un distributeur ou un dropper. Posé hors d'une région, il y
 * versait un seau ou remplissait ses coffres. Jugé d'après la place de la machine, visant le bloc devant elle.
 */
@Mixin({DispenserBlock.class, DropperBlock.class})
public abstract class DispenserMixin {
    @Inject(method = "dispenseFrom", at = @At("HEAD"), cancellable = true)
    private void eriniumspace$regions(ServerLevel level, BlockPos pos, CallbackInfo info) {
        BlockPos front = pos.relative(level.getBlockState(pos).getValue(DispenserBlock.FACING));
        if (!RegionProtection.mayDispense(level, pos, front)) {
            info.cancel();
        }
    }
}
