package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.RegionProtection;
import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Raison : un bateau qui tombe se brise sans passer par les dégâts ({@code kill()} dans {@code checkFallDamage}), donc sans
 * demander à Minecraft s'il est insensible. Il est demandé à la région avant : s'il doit être épargné, Minecraft le croit
 * déjà retiré et ne le brise pas ; ses passagers reçoivent leur chute comme d'habitude.
 */
@Mixin(Boat.class)
public abstract class BoatFallMixin {
    @Redirect(method = "checkFallDamage", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/vehicle/Boat;isRemoved()Z"))
    private boolean eriniumspace$keepWhole(Boat boat) {
        return boat.isRemoved()
                || !boat.level().isClientSide() && !RegionProtection.mayBeHarmed(boat, boat.damageSources().fall());
    }
}
