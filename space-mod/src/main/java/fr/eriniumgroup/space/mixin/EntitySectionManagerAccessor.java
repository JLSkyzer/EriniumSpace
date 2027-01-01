package fr.eriniumgroup.space.mixin;

import java.util.Queue;
import net.minecraft.world.level.entity.ChunkEntities;
import net.minecraft.world.level.entity.EntityPersistentStorage;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Là où un monde range ses entités, et là où il les écrit. */
@Mixin(PersistentEntitySectionManager.class)
public interface EntitySectionManagerAccessor {
    @Accessor("permanentStorage")
    EntityPersistentStorage<?> eriniumspace$storage();

    /** Toutes celles que le monde tient, même là où aucun morceau n'est chargé. */
    @Accessor("sectionStorage")
    EntitySectionStorage<?> eriniumspace$sections();

    /** Ce que le fil de lecture a lu, et que le monde n'a pas encore pris. */
    @Accessor("loadingInbox")
    Queue<ChunkEntities<?>> eriniumspace$read();

    /** Fait prendre au monde ce qui a été lu : les entités y entrent, leur morceau est lu. */
    @Invoker("processPendingLoads")
    void eriniumspace$takeRead();
}
