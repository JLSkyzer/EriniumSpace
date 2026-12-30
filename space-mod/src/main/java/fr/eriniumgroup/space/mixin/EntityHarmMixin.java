package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.RegionProtection;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Raison : Forge n'annonce les dégâts que des entités vivantes ({@code LivingAttackEvent}). Cadres, tableaux, bateaux,
 * wagonnets, cristaux, objets à terre, orbes, et les porte-armures (qui ne passent pas par le dégât des vivants) disent
 * d'abord à Minecraft s'ils sont insensibles : c'est là qu'une région qui les protège est demandée.
 */
@Mixin(Entity.class)
public abstract class EntityHarmMixin {
    @Inject(method = "isInvulnerableTo", at = @At("HEAD"), cancellable = true, require = 0)
    private void eriniumspace$spare(DamageSource source, CallbackInfoReturnable<Boolean> invulnerable) {
        Entity self = (Entity) (Object) this;
        if ((!(self instanceof LivingEntity) || self instanceof ArmorStand) && !self.level().isClientSide()
                && !RegionProtection.mayBeHarmed(self, source)) {
            invulnerable.setReturnValue(true);
        }
    }
}
