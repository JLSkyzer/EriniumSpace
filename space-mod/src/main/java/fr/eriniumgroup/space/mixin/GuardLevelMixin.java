package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.BlockGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raison : pour juger un {@code setBlock} d'un mod, il faut savoir quelle entité tournait. Aucun événement de Forge
 * n'encadre le tick d'une entité.
 */
@Mixin(ServerLevel.class)
public abstract class GuardLevelMixin {
    @Inject(method = "tickNonPassenger", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterEntity(Entity entity, CallbackInfo info) {
        BlockGuard.enter((ServerLevel) (Object) this, entity);
    }

    @Inject(method = "tickNonPassenger", at = @At("RETURN"), require = 0)
    private void eriniumspace$leaveEntity(Entity entity, CallbackInfo info) {
        BlockGuard.leave((ServerLevel) (Object) this);
    }

    @Inject(method = "tickPassenger", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterRider(Entity vehicle, Entity rider, CallbackInfo info) {
        BlockGuard.enter((ServerLevel) (Object) this, rider);
    }

    @Inject(method = "tickPassenger", at = @At("RETURN"), require = 0)
    private void eriniumspace$leaveRider(Entity vehicle, Entity rider, CallbackInfo info) {
        BlockGuard.leave((ServerLevel) (Object) this);
    }
}
