package fr.eriniumgroup.space.mixin;

import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** La force de la pluie et de l'orage au tick précédent, que Minecraft ne montre pas ; voir {@link ServerWeatherMixin}. */
@Mixin(Level.class)
public interface LevelWeatherAccessor {
    @Accessor("oRainLevel")
    float eriniumspace$rainBefore();

    @Accessor("oThunderLevel")
    float eriniumspace$thunderBefore();
}
