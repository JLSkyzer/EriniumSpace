package fr.eriniumgroup.space.alonetest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.server.LevelSeeds;
import fr.eriniumgroup.space.server.SpaceServer;
import java.nio.file.Files;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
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

    /** Seul, le moteur ne touche ni aux données d'un monde ni à sa graine : Minecraft garde ses données. */
    @GameTest(template = "empty")
    public static void aloneTheEngineLeavesTheWorldsAsMinecraftMadeThem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        helper.assertTrue(LevelSeeds.size() == 0, "seeds installed: " + LevelSeeds.size());
        for (ServerLevel level : server.getAllLevels()) {
            helper.assertTrue(!level.serverLevelData.getClass().getSimpleName().equals("EngineLevelData"),
                    level.dimension().location() + " has data of the engine");
        }
        helper.succeed();
    }
}
