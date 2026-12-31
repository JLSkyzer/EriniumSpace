package fr.eriniumgroup.space.alonetest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.server.SpaceServer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Seul, le moteur ne cherche pas ce qui se heurte : aucun mod ne le lui a demandé. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DormantCollisionGameTests {

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nothingDeclaredNothingLookedAt(GameTestHelper helper) {
        helper.runAfterDelay(100, () -> {
            helper.assertTrue(SpaceServer.dormant(), "the engine is awake");
            helper.assertTrue(SpaceServer.collisionWork() == 0, SpaceServer.collisionWork() + " things done for collisions");
            helper.succeed();
        });
    }
}
