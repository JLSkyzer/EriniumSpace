package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.RegionProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Raison : Forge n'a aucun événement pour la propagation du feu. Un incendie allumé au bord d'une région la brûlerait.
 * Les deux chemins de la propagation sont tenus : les blocs que le feu consume à côté de lui, et les nouveaux foyers.
 *
 * <p>Seulement des injections, qui s'ajoutent à celles des autres mods au lieu de leur disputer un appel, et sans
 * obligation d'aboutir : un mod qui remplace la propagation laisse le feu libre, dit au journal, au lieu d'empêcher le
 * démarrage ({@link SpaceMixinPlugin}).
 */
@Mixin(FireBlock.class)
public abstract class FireBlockMixin {
    /** Le foyer dont la propagation se calcule, pour le filtre des nouveaux foyers. */
    @Unique
    private static final ThreadLocal<BlockPos> eriniumspace$origin = new ThreadLocal<>();

    /** Consumer un voisin (et amorcer le TNT). Méthode ajoutée par Forge : son nom ne se remappe pas. */
    @Inject(method = "tryCatchFire", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void eriniumspace$burn(Level level, BlockPos pos, int chance, RandomSource random, int age,
            Direction face, CallbackInfo info) {
        // « face » est le côté du bloc tourné vers le feu.
        if (level instanceof ServerLevel world && !RegionProtection.mayBurn(world, pos.relative(face), pos)) {
            info.cancel();
        }
    }

    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void eriniumspace$from(BlockState fire, ServerLevel level, BlockPos origin, RandomSource random,
            CallbackInfo info) {
        eriniumspace$origin.set(origin);
    }

    /** Les foyers posés autour : une place interdite est donnée pour ininflammable. */
    @Inject(method = "getIgniteOdds(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void eriniumspace$spread(LevelReader level, BlockPos pos, CallbackInfoReturnable<Integer> odds) {
        BlockPos origin = eriniumspace$origin.get();
        if (level instanceof ServerLevel world && origin != null && !RegionProtection.mayBurn(world, origin, pos)) {
            odds.setReturnValue(0);
        }
    }
}
