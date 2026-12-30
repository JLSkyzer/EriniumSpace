package fr.eriniumgroup.space.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Les morceaux que la carte tient encore en mémoire sans les rendre : ni chargés, ni forcément écrits sur le disque.
 * Le vidage des parcelles doit les voir.
 */
@Mixin(ChunkMap.class)
public interface ChunkMapAccessor {
    @Invoker("getVisibleChunkIfPresent")
    ChunkHolder eriniumspace$visible(long pos);

    @Invoker("getChunks")
    Iterable<ChunkHolder> eriniumspace$chunks();

    @Invoker("save")
    boolean eriniumspace$save(ChunkAccess chunk);

    @Accessor("pendingUnloads")
    Long2ObjectLinkedOpenHashMap<ChunkHolder> eriniumspace$pendingUnloads();
}
