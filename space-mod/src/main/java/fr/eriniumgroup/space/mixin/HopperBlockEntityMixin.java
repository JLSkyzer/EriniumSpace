package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.RegionProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Raison : Forge n'a aucun événement pour ce que fait une trémie. Posée au bord d'une région, elle vidait ses coffres par
 * en dessous ou y versait ses objets. Les deux sens sont jugés d'après la place de la trémie, la cible décidant : ce
 * qu'elle verse (devant elle) et ce qu'elle prend (la case au-dessus d'elle, conteneur ou objets à terre). Le wagonnet
 * trémie passe par la même méthode de prise ({@code suckInItems}) : il est jugé de la même façon, d'après sa place.
 *
 * <p>Seulement des injections au début des deux méthodes, qui s'ajoutent à celles des autres mods et sans obligation
 * d'aboutir : un mod qui remplace le code des trémies les laisse libres, dit au journal ({@link SpaceMixinPlugin}), au lieu
 * d'empêcher le démarrage.
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperBlockEntityMixin {
    /**
     * Verser dans le conteneur devant la trémie. Forge a changé le dernier paramètre de cette méthode (la trémie au lieu de
     * son conteneur) : le nom du moteur de remappage ne la retrouve plus, on donne donc son nom Searge ({@code m_155562_},
     * celui des essais et de la production) et, au cas où, son nom officiel, sans remappage.
     */
    @Inject(method = {"m_155562_", "ejectItems"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void eriniumspace$eject(Level level, BlockPos pos, BlockState state, HopperBlockEntity hopper,
            CallbackInfoReturnable<Boolean> result) {
        if (level instanceof ServerLevel world && state.hasProperty(HopperBlock.FACING)
                && !RegionProtection.mayMoveItems(world, pos, pos.relative(state.getValue(HopperBlock.FACING)))) {
            result.setReturnValue(false);
        }
    }

    /** Prendre dans le conteneur ou les objets au-dessus de la trémie (ou du wagonnet). */
    @Inject(method = "suckInItems", at = @At("HEAD"), cancellable = true, require = 0)
    private static void eriniumspace$suck(Level level, Hopper hopper, CallbackInfoReturnable<Boolean> result) {
        if (level instanceof ServerLevel world) {
            BlockPos from = BlockPos.containing(hopper.getLevelX(), hopper.getLevelY(), hopper.getLevelZ());
            BlockPos source = BlockPos.containing(hopper.getLevelX(), hopper.getLevelY() + 1.0, hopper.getLevelZ());
            if (!RegionProtection.mayMoveItems(world, from, source)) {
                result.setReturnValue(false);
            }
        }
    }
}
