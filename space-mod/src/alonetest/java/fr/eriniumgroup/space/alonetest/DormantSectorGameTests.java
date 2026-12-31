package fr.eriniumgroup.space.alonetest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.server.SpaceServer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Seul, sans personne pour remplir l'espace, le moteur ne surveille aucun secteur. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DormantSectorGameTests {

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nothingDeclaredNoSectorWatched(GameTestHelper helper) {
        helper.runAfterDelay(100, () -> {
            helper.assertTrue(SpaceServer.dormant(), "the engine is awake");
            helper.assertTrue(SpaceServer.sectorsWatched() == 0, SpaceServer.sectorsWatched() + " sectors watched");
            helper.succeed();
        });
    }
}
