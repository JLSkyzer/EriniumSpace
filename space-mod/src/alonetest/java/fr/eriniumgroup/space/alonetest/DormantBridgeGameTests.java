package fr.eriniumgroup.space.alonetest;

import dev.axion.api.AxionApi;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import java.lang.reflect.Field;
import java.util.Collection;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/** Endormi, le moteur ne garde rien de ce que font les engins des autres : personne ne le lirait. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DormantBridgeGameTests {

    @GameTest(template = "empty")
    public static void asleepNothingPilesUpFromOtherCrafts(GameTestHelper helper) {
        if (!AxionBridge.ready()) {
            helper.succeed();
            return;
        }
        BlockPos at = helper.absolutePos(new BlockPos(1, 3, 1));
        for (int i = 0; i < 3; i++) {
            AxionApi.get().assemblies().spawn(helper.getLevel(),
                    new DefinitionRef(ResourceLocation.fromNamespaceAndPath("axion", "example/buggy")),
                    new Vec3(at.getX() + i * 5, at.getY(), at.getZ()), new Quaternionf()).remove();
        }
        int waiting = waiting();
        helper.assertTrue(waiting == 0, waiting + " notes of crafts kept by a sleeping engine");
        helper.succeed();
    }

    private static int waiting() {
        try {
            Class<?> type = Class.forName("fr.eriniumgroup.space.bridge.axion.AxionLifecycle");
            Field instance = type.getDeclaredField("INSTANCE");
            instance.setAccessible(true);
            Field seen = type.getDeclaredField("seen");
            seen.setAccessible(true);
            return ((Collection<?>) seen.get(instance.get(null))).size();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
