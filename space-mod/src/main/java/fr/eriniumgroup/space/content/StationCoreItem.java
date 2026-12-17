package fr.eriniumgroup.space.content;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.server.SpaceServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.util.FakePlayer;

/** Utilisé dans sa navette à l'arrêt, fonde une station. Renommé à l'enclume, il lui donne son nom. */
public final class StationCoreItem extends Item {
    StationCoreItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer who && !(who instanceof FakePlayer) && SpaceServer.get() != null) {
            String name = stack.hasCustomHoverName() ? stack.getHoverName().getString() : null;
            try {
                SpaceServer.get().shuttles().foundStation(who, name);
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
            } catch (IllegalArgumentException e) {
                // Une clé de traduction connue est traduite, tout autre message s'affiche tel quel.
                who.displayClientMessage(Component.translatable(e.getMessage()), true);
            } catch (SpaceRefusedException e) {
                who.displayClientMessage(Component.translatable("message.eriniumspace.protected"), true);
                EriniumSpace.LOGGER.info("Station of {} refused: {}", who.getGameProfile().getName(), e.getMessage());
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}
