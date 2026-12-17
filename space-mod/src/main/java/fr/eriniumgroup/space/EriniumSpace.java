package fr.eriniumgroup.space;

import com.mojang.logging.LogUtils;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.bridge.rank.RankBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.Definitions;
import fr.eriniumgroup.space.server.Registrations;
import fr.eriniumgroup.space.server.SpaceCommands;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.server.StationProtection;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.fml.ModLoader;
import net.minecraftforge.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(EriniumSpace.ID)
public final class EriniumSpace {
    public static final String ID = "eriniumspace";
    public static final Logger LOGGER = LogUtils.getLogger();

    private static final Registrations REGISTRATIONS = new Registrations();

    public EriniumSpace(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.SERVER, SpaceConfig.SPEC);
        // Une fois tous les mods construits : chacun déclare à son tour, des deux côtés.
        context.getModEventBus().addListener((FMLLoadCompleteEvent event) -> event.enqueueWork(
                () -> {
                    RankBridge.register();
                    ModLoader.get().postEventWrapContainerInModOrder(REGISTRATIONS);
                }));
        SpaceApi.install(SpaceServer::service);
        SpaceContent.register(context.getModEventBus());
        SpaceNetwork.register();
        MinecraftForge.EVENT_BUS.addListener((AddReloadListenerEvent event) -> event.addListener(new Definitions()));
        MinecraftForge.EVENT_BUS.register(new SpaceServer.Events());
        MinecraftForge.EVENT_BUS.register(new SpaceCommands.Events());
        MinecraftForge.EVENT_BUS.register(new StationProtection());
    }

    /** Ce que les mods ont déclaré. */
    public static Registrations registrations() {
        return REGISTRATIONS;
    }
}
