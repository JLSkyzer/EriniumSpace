package fr.eriniumgroup.space.mixin;

import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.chunk.storage.IOWorker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Le fil qui écrit les entités sur le disque. */
@Mixin(EntityStorage.class)
public interface EntityStorageAccessor {
    @Accessor("worker")
    IOWorker eriniumspace$worker();
}
