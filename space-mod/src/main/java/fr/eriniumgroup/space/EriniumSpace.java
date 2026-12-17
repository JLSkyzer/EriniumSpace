package fr.eriniumgroup.space;

import com.mojang.logging.LogUtils;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.Definitions;
import fr.eriniumgroup.space.server.SpaceCommands;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.server.StationProtection;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(EriniumSpace.ID)
public final class EriniumSpace {
    public static final String ID = "eriniumspace";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EriniumSpace(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.COMMON, SpaceConfig.SPEC);
        SpaceContent.register(context.getModEventBus());
        SpaceNetwork.register();
        MinecraftForge.EVENT_BUS.addListener((AddReloadListenerEvent event) -> event.addListener(new Definitions()));
        MinecraftForge.EVENT_BUS.register(new SpaceServer.Events());
        MinecraftForge.EVENT_BUS.register(new SpaceCommands.Events());
        MinecraftForge.EVENT_BUS.register(new StationProtection());
    }
}
