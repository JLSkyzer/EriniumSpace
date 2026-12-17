package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.RegionProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raison : Forge n'a aucun événement pour un bloc tombant qui se pose. Lâché au-dessus ou lancé de côté, il entrait
 * dans une région. Refusé, il devient un objet, comme sur une torche.
 */
@Mixin(FallingBlockEntity.class)
public abstract class FallingBlockMixin {
    @Inject(method = "tick", cancellable = true, require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/"
            + "Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private void eriniumspace$land(CallbackInfo info) {
        FallingBlockEntity falling = (FallingBlockEntity) (Object) this;
        // Le point de départ n'est pas sauvegardé : relu du disque, un bloc ne sait plus d'où il vient.
        BlockPos start = falling.getStartPos();
        if (falling.level() instanceof ServerLevel level && !start.equals(BlockPos.ZERO)
                && !RegionProtection.mayFall(level, start, falling.blockPosition())) {
            if (falling.dropItem && level.getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) {
                falling.spawnAtLocation(falling.getBlockState().getBlock());
            }
            falling.discard();
            info.cancel();
        }
    }
}
