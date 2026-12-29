package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.WeatherStrength;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Raison : Minecraft accepte une force de pluie de 0 à 1 ({@code setRainLevel}), mais son tick la ramène d'un centième
 * vers 0 ou vers 1 selon les seuls drapeaux « il pleut » et « il y a de l'orage » ; aucun événement de Forge n'est entre ce
 * calcul et son envoi aux joueurs. On ne change que le plafond de ce calcul, pour les mondes dont une loi dit la force :
 * la montée et la descente restent celles de Minecraft, qui envoie lui-même la valeur à ses joueurs. Les autres mondes ne
 * sont pas touchés. Facultatif : sans lui, pluie et orage sont pleins ou nuls.
 */
@Mixin(ServerLevel.class)
public abstract class ServerWeatherMixin implements WeatherStrength {
    @Unique
    private boolean eriniumspace$driven;
    @Unique
    private float eriniumspace$rain;
    @Unique
    private float eriniumspace$thunder;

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
}
