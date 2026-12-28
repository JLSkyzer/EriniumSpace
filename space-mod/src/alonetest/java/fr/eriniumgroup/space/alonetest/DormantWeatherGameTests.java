package fr.eriniumgroup.space.alonetest;

import dev.axion.api.AxionApi;
import dev.axion.api.physics.DistanceScaleSetting.Source;
import dev.axion.api.physics.EnvironmentZone;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Seul, le moteur ne touche pas au temps : ni vent, ni pluie, ni mouillé pour AxionEngine. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DormantWeatherGameTests {

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nothingChangesWithoutDeclaration(GameTestHelper helper) {
        if (!AxionBridge.ready()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        // De quoi laisser passer plusieurs passages d'un moteur éveillé.
        helper.runAfterDelay(60, () -> {
            Source wind = AxionApi.get().physics().environment(level).wind();
            List<String> zones = AxionApi.get().physics().environmentZones(level.dimension()).zones().stream()
                    .map(EnvironmentZone::id).filter(id -> id.startsWith(EriniumSpace.ID + ":")).toList();
            helper.assertTrue(wind != Source.API, "a wind was given: " + wind);
            helper.assertTrue(zones.isEmpty(), "zones of the engine: " + zones);
            helper.succeed();
        });
    }
}
