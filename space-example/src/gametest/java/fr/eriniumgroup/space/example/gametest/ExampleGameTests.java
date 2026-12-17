package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class ExampleGameTests {

    @GameTest(template = "empty")
    public static void exampleIsLoaded(GameTestHelper helper) {
        helper.assertTrue(ModList.get().isLoaded(EriniumSpaceExample.ID), "the example mod is not loaded");
        helper.assertTrue(ModList.get().isLoaded("eriniumspace"), "the engine is not loaded next to the example");
        helper.assertTrue(SpaceApi.version() == SpaceApi.VERSION,
                "compiled against API " + SpaceApi.VERSION + ", running " + SpaceApi.version());
        helper.succeed();
    }
}
