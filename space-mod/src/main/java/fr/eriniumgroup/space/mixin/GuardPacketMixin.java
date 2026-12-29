package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.BlockGuard;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Raison : ce qu'un mod fait dans son écran, sur une entité ou en relâchant son objet est le geste de ce joueur. Ces
 * méthodes repassent d'elles-mêmes au fil du serveur en levant : sur le fil du réseau {@code BlockGuard} ignore l'entrée,
 * et la sortie n'est pas atteinte.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class GuardPacketMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = {"handleInteract", "handlePlayerAction", "handleContainerClick",
            "handleContainerButtonClick"}, at = @At("HEAD"), require = 0)
    private void eriniumspace$enterPacket(CallbackInfo info) {
        BlockGuard.enter(player.level(), player);
    }

    @Inject(method = {"handleInteract", "handlePlayerAction", "handleContainerClick",
            "handleContainerButtonClick"}, at = @At("RETURN"), require = 0)
    private void eriniumspace$leavePacket(CallbackInfo info) {
        BlockGuard.leave(player.level());
    }
}
