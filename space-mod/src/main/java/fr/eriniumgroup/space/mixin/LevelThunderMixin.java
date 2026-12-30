package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.WeatherStrength;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Raison : Minecraft refuse l'orage à un monde sans ciel ou sous un plafond, et la pluie qui mouille à un monde sans
 * lumière du ciel, même quand {@link ServerWeatherMixin} lui en donne la force. On ne répond à sa place que pour un monde
 * dont une loi dit la météo ; les règles restent les siennes (la pluie ne tombe qu'au-dessus du plus haut bloc, dans un
 * biome qui en a). Facultatif.
 */
@Mixin(Level.class)
public abstract class LevelThunderMixin {
    @Inject(method = "isThundering", at = @At("HEAD"), cancellable = true, require = 0)
    private void eriniumspace$thundering(CallbackInfoReturnable<Boolean> callback) {
        Level level = (Level) (Object) this;
        if (level instanceof WeatherStrength weather && weather.eriniumspace$driven()
                && (!level.dimensionType().hasSkyLight() || level.dimensionType().hasCeiling())) {
            callback.setReturnValue(level.getThunderLevel(1) > 0.9F);
        }
    }

    @Inject(method = "isRainingAt", at = @At("HEAD"), cancellable = true, require = 0)
    private void eriniumspace$rainingAt(BlockPos pos, CallbackInfoReturnable<Boolean> callback) {
        Level level = (Level) (Object) this;
        if (level instanceof WeatherStrength weather && weather.eriniumspace$driven()
                && !level.dimensionType().hasSkyLight()) {
            callback.setReturnValue(level.isRaining()
                    && level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pos).getY() <= pos.getY()
                    && level.getBiome(pos).value().getPrecipitationAt(pos) == Biome.Precipitation.RAIN);
        }
    }
}
