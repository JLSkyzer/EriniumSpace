package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.BlockGuard;
import fr.eriniumgroup.space.server.GuardedSection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Raison : un {@code setBlock} d'un autre mod n'annonce aucun événement. Toute écriture d'un bloc d'un chunk passe par sa
 * section ({@code Level.setBlock}, {@code LevelChunk.setBlockState} et les écritures directes dans la section). Refuser,
 * c'est rendre le nouvel état comme ancien : le chunk croit n'avoir rien changé et {@code setBlock} rend faux.
 *
 * <p>Chemin chaud : une section que le serveur n'a pas suivie (génération, client) ou un serveur sans type qui surveille
 * ne coûtent que la lecture d'un champ.
 */
@Mixin(LevelChunkSection.class)
public abstract class LevelChunkSectionMixin implements GuardedSection {
    @Unique
    private ServerLevel eriniumspace$level;
    @Unique
    private int eriniumspace$minX;
    @Unique
    private int eriniumspace$minY;
    @Unique
    private int eriniumspace$minZ;

    @Override
    public void eriniumspace$follow(ServerLevel level, int minX, int minY, int minZ) {
        eriniumspace$level = level;
        eriniumspace$minX = minX;
        eriniumspace$minY = minY;
        eriniumspace$minZ = minZ;
    }

    @Inject(method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void eriniumspace$guard(int x, int y, int z, BlockState state, boolean locked,
            CallbackInfoReturnable<BlockState> previous) {
        ServerLevel level = eriniumspace$level;
        if (level != null && !BlockGuard.allows(level, eriniumspace$minX + x, eriniumspace$minY + y,
                eriniumspace$minZ + z, ((LevelChunkSection) (Object) this).getBlockState(x, y, z), state)) {
            previous.setReturnValue(state);
        }
    }
}
