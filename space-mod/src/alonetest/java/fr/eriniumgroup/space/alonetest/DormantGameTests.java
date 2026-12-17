package fr.eriniumgroup.space.alonetest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.server.SpaceServer;
import java.nio.file.Files;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Seul, le moteur ne fait rien. Ces essais tournent sans les données ni les déclarations des autres essais, qui le
 * réveilleraient : {@code :space-mod:runGameTestServer -Palone}.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DormantGameTests {

    @GameTest(template = "empty")
    public static void aloneTheEngineSleeps(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        helper.assertTrue(SpaceServer.get() == null, "no space server");
        helper.assertTrue(!Files.exists(server.getWorldPath(new LevelResource(EriniumSpace.ID))),
                "no folder in the world");
        helper.assertTrue(!server.getCommands().getDispatcher().getRoot().getChild("space")
                .canUse(server.createCommandSourceStack()), "no /space command");
        helper.succeed();
    }
}
