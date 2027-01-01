package fr.eriniumgroup.space.mixin;

import net.minecraft.world.level.entity.EntityPersistentStorage;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Là où un monde range ses entités, et là où il les écrit. */
@Mixin(PersistentEntitySectionManager.class)
public interface EntitySectionManagerAccessor {
    @Accessor("permanentStorage")
    EntityPersistentStorage<?> eriniumspace$storage();

    /** Toutes celles que le monde tient, même là où aucun morceau n'est chargé. */
    @Accessor("sectionStorage")
    EntitySectionStorage<?> eriniumspace$sections();
}
