package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.RuntimeState;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import java.util.Optional;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DependencyGameTests {

    /**
     * Avec {@code -PaxionOff}, AxionEngine est désactivé : le moteur doit le voir et continuer. Sinon il doit tourner,
     * ce qui prouve sous Windows que le jar publié porte sa bibliothèque native.
     */
    @GameTest(template = "empty")
    public static void axionIsLoaded(GameTestHelper helper) {
        Optional<AxionApi> api = AxionApi.getIfReady();
        helper.assertTrue(api.isPresent(), "the AxionEngine API is not available");
        RuntimeState state = api.get().state();
        String seen = state + " " + api.get().stateCauses();
        EriniumSpace.LOGGER.info("AxionEngine state in game tests: {}", seen);
        if ("false".equals(System.getProperty("axion.general.enabled"))) {
            helper.assertTrue(state == RuntimeState.DISABLED, "AxionEngine should be disabled: " + seen);
            helper.assertTrue(!AxionBridge.ready(), "the bridge should say AxionEngine is not ready");
        } else if (System.getProperty("os.name").startsWith("Windows")) {
            helper.assertTrue(state == RuntimeState.READY, "AxionEngine is not ready: " + seen);
            helper.assertTrue(AxionBridge.ready(), "the bridge should say AxionEngine is ready");
        }
        helper.succeed();
    }
}
