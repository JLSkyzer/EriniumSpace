package fr.eriniumgroup.space.example;

import com.mojang.logging.LogUtils;
import fr.eriniumgroup.space.example.common.Declarations;
import fr.eriniumgroup.space.example.content.ExampleContent;
import fr.eriniumgroup.space.example.network.ExampleNetwork;
import fr.eriniumgroup.space.example.server.Areas;
import fr.eriniumgroup.space.example.server.Commands;
import fr.eriniumgroup.space.example.server.Events;
import fr.eriniumgroup.space.example.server.Shuttles;
import fr.eriniumgroup.space.example.server.Suits;
import fr.eriniumgroup.space.example.server.Ticks;
import fr.eriniumgroup.space.example.skiff.Autopilot;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * Le mod d'exemple : tout ce qu'on voit et manipule, des navettes, des stations et un ciel, construit avec l'API
 * seule.
 */
@Mod(EriniumSpaceExample.ID)
public final class EriniumSpaceExample {
    public static final String ID = "eriniumspace_example";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EriniumSpaceExample(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.SERVER, ExampleConfig.SPEC);
        context.registerConfig(ModConfig.Type.CLIENT, ExampleClientConfig.SPEC);
        ExampleContent.register(context.getModEventBus());
        context.getModEventBus().addListener(Declarations::register);
        ExampleNetwork.register();
        MinecraftForge.EVENT_BUS.register(new Areas.Refusals());
        MinecraftForge.EVENT_BUS.register(new Shuttles.Departures());
        MinecraftForge.EVENT_BUS.register(new Events());
        MinecraftForge.EVENT_BUS.register(new Commands());
        MinecraftForge.EVENT_BUS.register(new Ticks());
        MinecraftForge.EVENT_BUS.register(new Autopilot());
        MinecraftForge.EVENT_BUS.register(new Suits());
    }
}
