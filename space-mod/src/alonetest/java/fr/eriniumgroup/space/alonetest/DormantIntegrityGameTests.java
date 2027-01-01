package fr.eriniumgroup.space.alonetest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.server.SpaceServer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Seul, le moteur ne regarde les points de rien : aucun mod n'en a donné. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DormantIntegrityGameTests {

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nothingDeclaredNothingHurt(GameTestHelper helper) {
        helper.runAfterDelay(100, () -> {
            helper.assertTrue(SpaceServer.dormant(), "the engine is awake");
            helper.assertTrue(SpaceServer.integrityWork() == 0, SpaceServer.integrityWork() + " things looked at for their points");
            helper.succeed();
        });
    }
}
