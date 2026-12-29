package fr.eriniumgroup.space.mixin;

import fr.eriniumgroup.space.server.BlockGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Raison : un {@code setBlock} d'un objet ou d'un bloc de mod pendant le geste d'un joueur est le sien. */
@Mixin(ServerPlayerGameMode.class)
public abstract class GuardGestureMixin {
    @Shadow
    @Final
    protected ServerPlayer player;

    @Inject(method = "useItemOn", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterUse(ServerPlayer who, Level level, ItemStack stack, InteractionHand hand,
            BlockHitResult hit, CallbackInfoReturnable<InteractionResult> result) {
        BlockGuard.enter(level, who);
    }

    @Inject(method = "useItemOn", at = @At("RETURN"), require = 0)
    private void eriniumspace$leaveUse(ServerPlayer who, Level level, ItemStack stack, InteractionHand hand,
            BlockHitResult hit, CallbackInfoReturnable<InteractionResult> result) {
        BlockGuard.leave(level);
    }

    @Inject(method = "useItem", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterItem(ServerPlayer who, Level level, ItemStack stack, InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> result) {
        BlockGuard.enter(level, who);
    }

    @Inject(method = "useItem", at = @At("RETURN"), require = 0)
    private void eriniumspace$leaveItem(ServerPlayer who, Level level, ItemStack stack, InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> result) {
        BlockGuard.leave(level);
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), require = 0)
    private void eriniumspace$enterBreak(BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        BlockGuard.enter(player.level(), player);
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"), require = 0)
    private void eriniumspace$leaveBreak(BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        BlockGuard.leave(player.level());
    }
}
