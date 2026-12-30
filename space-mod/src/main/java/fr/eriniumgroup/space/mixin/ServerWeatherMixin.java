package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.WeatherStrength;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raison : Minecraft accepte une force de pluie de 0 à 1 ({@code setRainLevel}), mais son tick la ramène d'un centième
 * vers 0 ou vers 1 selon les seuls drapeaux « il pleut » et « il y a de l'orage » ; aucun événement de Forge n'est entre ce
 * calcul et son envoi aux joueurs. On ne change que le plafond de ce calcul, pour les mondes dont une loi dit la force :
 * la montée et la descente restent celles de Minecraft, qui envoie lui-même la valeur à ses joueurs. Un monde sans ciel
 * fait exception : Minecraft n'y calcule rien, le même calcul est alors fait avant le sien, qui n'a plus qu'à envoyer. Les
 * autres mondes ne sont pas touchés. Facultatif : sans lui, pluie et orage sont pleins ou nuls, et nuls sans ciel.
 */
@Mixin(ServerLevel.class)
public abstract class ServerWeatherMixin implements WeatherStrength {
    @Unique
    private boolean eriniumspace$driven;
    @Unique
    private float eriniumspace$rain;
    @Unique
    private float eriniumspace$thunder;
    /** Un monde sans ciel dont la pluie vient de nous et n'est pas encore retombée. */
    @Unique
    private boolean eriniumspace$skyless;

    @Override
    public void eriniumspace$strength(float rain, float thunder) {
        eriniumspace$driven = rain >= 0;
        eriniumspace$rain = rain;
        eriniumspace$thunder = thunder;
    }

    /** Le premier plafond du tick est celui de l'orage. */
    @ModifyArg(method = "advanceWeatherCycle", index = 2, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(FFF)F", ordinal = 0))
    private float eriniumspace$thunderCap(float most) {
        return eriniumspace$driven ? Math.max(eriniumspace$thunder,
                ((LevelWeatherAccessor) this).eriniumspace$thunderBefore() - 0.01F) : most;
    }

    @ModifyArg(method = "advanceWeatherCycle", index = 2, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(FFF)F", ordinal = 1))
    private float eriniumspace$rainCap(float most) {
        return eriniumspace$driven ? Math.max(eriniumspace$rain,
                ((LevelWeatherAccessor) this).eriniumspace$rainBefore() - 0.01F) : most;
    }

    @Override
    public boolean eriniumspace$driven() {
        return eriniumspace$driven;
    }

    @Inject(method = "advanceWeatherCycle", at = @At("HEAD"), require = 0)
    private void eriniumspace$skylessCycle(CallbackInfo callback) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (level.dimensionType().hasSkyLight() || !eriniumspace$driven && !eriniumspace$skyless) {
            return;
        }
        LevelWeatherAccessor weather = (LevelWeatherAccessor) level;
        float rain = weather.eriniumspace$rain();
        float thunder = weather.eriniumspace$thunder();
        float rainWanted = eriniumspace$driven ? eriniumspace$rain : 0;
        float thunderWanted = eriniumspace$driven ? eriniumspace$thunder : 0;
        weather.eriniumspace$setRainBefore(rain);
        weather.eriniumspace$setThunderBefore(thunder);
        weather.eriniumspace$setRain(rain < rainWanted ? Math.min(rain + 0.01F, rainWanted)
                : Math.max(rain - 0.01F, rainWanted));
        weather.eriniumspace$setThunder(thunder < thunderWanted ? Math.min(thunder + 0.01F, thunderWanted)
                : Math.max(thunder - 0.01F, thunderWanted));
        eriniumspace$skyless = eriniumspace$driven || rain > 0 || thunder > 0;
    }
}
