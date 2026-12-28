package fr.eriniumgroup.space.client;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.client.SpaceClientApi;
import java.util.Optional;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** Branche le moteur sur l'API du client et demande aux mods ce qu'ils y ajoutent. */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
final class ClientSetup {
    private ClientSetup() {
    }

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        ClientView.INSTANCE.observe(ClientEvents::observe);
        SpaceClientApi.install(() -> ClientView.INSTANCE.received() ? Optional.of(ClientView.INSTANCE) : Optional.empty());
        event.enqueueWork(() -> ModLoader.get().postEvent(PassageVeils.INSTANCE));
    }
}
