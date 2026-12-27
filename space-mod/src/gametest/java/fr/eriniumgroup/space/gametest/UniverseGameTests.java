package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.server.Definitions;
import fr.eriniumgroup.space.server.SpaceServer;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class UniverseGameTests {
    private static ResourceKey<Level> dimension(String path) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, path));
    }

    @GameTest(template = "empty")
    public static void shippedUniverseIsLoaded(GameTestHelper helper) {
        helper.assertTrue(Definitions.problems().isEmpty(), "definition problems: " + Definitions.problems());
        var space = SpaceApi.require(helper.getLevel().getServer());
        // Les astres que l'univers procédural a engendrés ne sont pas ceux qui sont livrés.
        long bodies = space.universe().bodies().stream().filter(body -> !space.procedural().generated(body.id())).count();
        helper.assertTrue(bodies == 4, "expected 4 bodies, got " + bodies);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void spaceDimensionExists(GameTestHelper helper) {
        helper.assertTrue(helper.getLevel().getServer().getLevel(dimension("space")) != null,
                "eriniumspace:space is missing");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void clockRunsAndObeysCommands(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        SpaceServer space = SpaceServer.get();
        helper.assertTrue(space != null, "space server is not running");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "space time rate 100");
        double before = space.simulation().clock().time();
        helper.runAfterDelay(20, () -> {
            double elapsed = space.simulation().clock().time() - before;
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "space time rate 1");
            helper.assertTrue(elapsed >= 90 && elapsed <= 110, "20 ticks at x100 should be 100 s, got " + elapsed);
            helper.succeed();
        });
    }
}
