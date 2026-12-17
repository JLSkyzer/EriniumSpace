package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.RegionProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raison : Forge n'a aucun événement pour la propagation du feu. Un incendie allumé au bord d'une région la brûlerait.
 * Les deux chemins de la propagation sont tenus : les blocs que le feu consume à côté de lui, et les nouveaux foyers.
 */
@Mixin(FireBlock.class)
public abstract class FireBlockMixin {
    /** Consumer un voisin (et amorcer le TNT). Méthode ajoutée par Forge : son nom ne se remappe pas. */
    @Inject(method = "tryCatchFire", at = @At("HEAD"), cancellable = true, remap = false)
    private void eriniumspace$burn(Level level, BlockPos pos, int chance, RandomSource random, int age,
            Direction face, CallbackInfo info) {
        // « face » est le côté du bloc tourné vers le feu.
        if (level instanceof ServerLevel world && !RegionProtection.mayBurn(world, pos.relative(face), pos)) {
            info.cancel();
        }
    }

    /** Les foyers posés autour, et la mise à jour de l'âge du feu lui-même, qui reste libre. */
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;"
            + "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean eriniumspace$spread(ServerLevel world, BlockPos pos, BlockState placed, int flags,
            BlockState fire, ServerLevel level, BlockPos origin, RandomSource random) {
        return (pos.equals(origin) || RegionProtection.mayBurn(world, origin, pos))
                && world.setBlock(pos, placed, flags);
    }
}
