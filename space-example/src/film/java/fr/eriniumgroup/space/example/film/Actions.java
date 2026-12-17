package fr.eriniumgroup.space.example.film;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Les gestes d'un joueur, joués par le client comme s'il cliquait : le serveur les reçoit et les vérifie. */
final class Actions {
    private Actions() {
    }

    /** Le bloc de ce type le plus proche du joueur, à portée de main. */
    static BlockPos nearest(Block block) {
        BlockPos at = Minecraft.getInstance().player.blockPosition();
        return BlockPos.findClosestMatch(at, 6, 6, pos -> Minecraft.getInstance().level.getBlockState(pos).is(block))
                .orElseThrow(() -> new IllegalStateException("no " + block + " near " + at));
    }

    static Runnable use(Block block) {
        return () -> {
            Minecraft mc = Minecraft.getInstance();
            BlockPos pos = nearest(block);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            mc.player.swing(InteractionHand.MAIN_HAND);
        };
    }

    static Runnable useHeld() {
        return () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            mc.player.swing(InteractionHand.MAIN_HAND);
        };
    }

    /** Appuie sur le bouton de l'écran ouvert dont le texte contient {@code text}, en tournant les pages. */
    static Runnable click(String text) {
        return () -> {
            Minecraft mc = Minecraft.getInstance();
            for (int page = 0; page < 20 && mc.screen != null; page++) {
                if (press(mc, text, false)) {
                    return;
                }
                if (!press(mc, ">", true)) {
                    break;
                }
            }
            throw new IllegalStateException("no button " + text + " on " + mc.screen);
        };
    }

    private static boolean press(Minecraft mc, String text, boolean exact) {
        for (GuiEventListener child : mc.screen.children()) {
            if (child instanceof Button button && (exact ? button.getMessage().getString().equals(text)
                    : button.getMessage().getString().contains(text))) {
                button.onPress();
                return true;
            }
        }
        return false;
    }

    static Runnable close() {
        return () -> Minecraft.getInstance().player.closeContainer();
    }
}
