package fr.eriniumgroup.space.mixin;

import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** La force de la pluie et de l'orage, que Minecraft ne montre pas ; voir {@link ServerWeatherMixin}. */
@Mixin(Level.class)
public interface LevelWeatherAccessor {
    @Accessor("oRainLevel")
    float eriniumspace$rainBefore();

    @Accessor("oThunderLevel")
    float eriniumspace$thunderBefore();

    // Écrites seulement pour un monde sans ciel, où Minecraft ne les calcule pas.

    @Accessor("oRainLevel")
    void eriniumspace$setRainBefore(float value);

    @Accessor("oThunderLevel")
    void eriniumspace$setThunderBefore(float value);

    @Accessor("rainLevel")
    float eriniumspace$rain();

    @Accessor("rainLevel")
    void eriniumspace$setRain(float value);

    @Accessor("thunderLevel")
    float eriniumspace$thunder();

    @Accessor("thunderLevel")
    void eriniumspace$setThunder(float value);
}
