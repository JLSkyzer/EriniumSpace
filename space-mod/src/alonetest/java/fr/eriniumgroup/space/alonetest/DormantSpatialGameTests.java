package fr.eriniumgroup.space.alonetest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.server.SpaceServer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Seul, le moteur ne range rien pour des recherches que personne ne fait. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DormantSpatialGameTests {

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nothingDeclaredNothingIndexed(GameTestHelper helper) {
        helper.runAfterDelay(100, () -> {
            helper.assertTrue(SpaceServer.dormant(), "the engine is awake");
            helper.assertTrue(SpaceServer.spatialSize() == 0, SpaceServer.spatialSize() + " things sorted");
            helper.succeed();
        });
    }
}
