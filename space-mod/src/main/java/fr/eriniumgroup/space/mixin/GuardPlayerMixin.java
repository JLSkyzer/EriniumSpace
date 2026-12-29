package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.BlockGuard;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Raison : ce qu'un objet tenu ou porté fait à chaque tick d'un joueur est le geste de ce joueur. */
@Mixin(ServerPlayer.class)
public abstract class GuardPlayerMixin {
    @Inject(method = "doTick", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterPlayer(CallbackInfo info) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        BlockGuard.enter(player.level(), player);
    }

    @Inject(method = "doTick", at = @At("RETURN"), require = 0)
    private void eriniumspace$leavePlayer(CallbackInfo info) {
        BlockGuard.leave(((ServerPlayer) (Object) this).level());
    }
}
