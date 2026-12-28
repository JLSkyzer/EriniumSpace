package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceClientConfig;
import fr.eriniumgroup.space.network.SpaceNetwork;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT)
public final class ClientEvents {
    /** Ce que ce client a demandé à ce serveur pour la pression. */
    private static boolean asked;

    private ClientEvents() {
    }

    /** La pression n'est demandée que si le réglage la veut, et redemandée quand il change. */
    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && Minecraft.getInstance().player != null
                && Minecraft.getInstance().getConnection() != null) {
            boolean wanted = SpaceClientConfig.VACUUM_SOUND.get();
            if (wanted != asked) {
                asked = wanted;
                SpaceNetwork.sendListen(wanted);
            }
        }
    }

    @SubscribeEvent
    public static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        asked = false;
        ClientClock.reset();
        ClientView.INSTANCE.reset();
    }
}
