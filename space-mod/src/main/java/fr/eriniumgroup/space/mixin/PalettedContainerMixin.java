package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.GuardedPalette;
import fr.eriniumgroup.space.server.GuardedSection;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Raison : un mod qui écrit dans la palette d'une section ({@code getStates().set}) passe à côté de la section, donc de
 * {@link LevelChunkSectionMixin}. Seules les palettes de blocs de sections suivies sont jugées : les autres (biomes,
 * génération, client) ne coûtent que la lecture d'un champ.
 */
@Mixin(PalettedContainer.class)
public abstract class PalettedContainerMixin<T> implements GuardedPalette {
    @Unique
    private GuardedSection eriniumspace$section;

    @Shadow
    public abstract T get(int x, int y, int z);

    @Override
    public void eriniumspace$follow(GuardedSection section) {
        eriniumspace$section = section;
    }

    @Unique
    private boolean eriniumspace$refuses(int x, int y, int z, T value) {
        GuardedSection section = eriniumspace$section;
        return section != null && !section.eriniumspace$judge(x, y, z, (BlockState) get(x, y, z), (BlockState) value);
    }

    @Inject(method = "set(IIILjava/lang/Object;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void eriniumspace$set(int x, int y, int z, T value, CallbackInfo write) {
        if (eriniumspace$refuses(x, y, z, value)) {
            write.cancel();
        }
    }

    @Inject(method = "getAndSet(IIILjava/lang/Object;)Ljava/lang/Object;", at = @At("HEAD"), cancellable = true,
            require = 0)
    private void eriniumspace$swap(int x, int y, int z, T value, CallbackInfoReturnable<T> previous) {
        // Rendre le nouveau comme ancien : qui écrit croit n'avoir rien changé.
        if (eriniumspace$refuses(x, y, z, value)) {
            previous.setReturnValue(value);
        }
    }

    @Inject(method = "getAndSetUnchecked(IIILjava/lang/Object;)Ljava/lang/Object;", at = @At("HEAD"),
            cancellable = true, require = 0)
    private void eriniumspace$swapUnchecked(int x, int y, int z, T value, CallbackInfoReturnable<T> previous) {
        if (eriniumspace$refuses(x, y, z, value)) {
            previous.setReturnValue(value);
        }
    }
}
