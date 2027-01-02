package fr.eriniumgroup.space.example.skiff;

import dev.axion.api.content.AxionContent;
import dev.axion.api.content.ContentProvider;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.client.SkiffInput;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;

/**
 * What the example gives AxionEngine: the skiff's definition and model (the {@code axion/} folder of this jar) and its
 * controller. AxionEngine reads it at start-up, through a message it receives from every mod that has content.
 *
 * <p>This is the only class that talks to AxionEngine for the content; the engine itself (Erinium Space) works without
 * AxionEngine, and so does this mod: with the library absent, nothing is sent and a skiff stays a vessel without a craft.
 */
@Mod.EventBusSubscriber(modid = EriniumSpaceExample.ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class SkiffContent {
    private SkiffContent() {
    }

    @SubscribeEvent
    public static void send(InterModEnqueueEvent event) {
        if (!ModList.get().isLoaded(AxionContent.MOD_ID)) {
            return;
        }
        InterModComms.sendTo(AxionContent.MOD_ID, AxionContent.REGISTER, () -> (ContentProvider) registrar -> {
            // axion/definitions/skiff.json becomes <this mod>:skiff, axion/models/skiff.glb <this mod>:models/skiff.glb.
            registrar.registerFolder("axion/");
            // Named by the definition: "vehicle": {"controllers": ["eriniumspace_example:skiff"]}.
            registrar.registerController("skiff", new SkiffController());
            // AxionEngine has no key of its own: pitch, roll and yaw come from ours. A dedicated server has no keys at all.
            if (FMLEnvironment.dist == Dist.CLIENT) {
                SkiffInput.register(registrar);
            }
            EriniumSpaceExample.LOGGER.info("Skiff content sent to AxionEngine as {}", registrar.modId());
        });
    }
}
