package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.BlockGuard;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Raison : pour juger un {@code setBlock} d'une machine, il faut savoir quel bloc-entité tournait, et d'où. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class GuardBlockEntityMixin {
    @Shadow
    @Final
    private BlockEntity blockEntity;

    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterMachine(CallbackInfo info) {
        if (blockEntity.getLevel() != null) {
            BlockGuard.enter(blockEntity.getLevel(), blockEntity.getBlockPos());
        }
    }

    @Inject(method = "tick", at = @At("RETURN"), require = 0)
    private void eriniumspace$leaveMachine(CallbackInfo info) {
        if (blockEntity.getLevel() != null) {
            BlockGuard.leave(blockEntity.getLevel());
        }
    }
}
