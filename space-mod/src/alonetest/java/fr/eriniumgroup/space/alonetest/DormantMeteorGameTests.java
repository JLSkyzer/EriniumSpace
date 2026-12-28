package fr.eriniumgroup.space.alonetest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.meteors.MeteorSpawnEvent;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Seul, le moteur ne fait tomber aucune météorite et n'en propose pas le service. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DormantMeteorGameTests {

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void nothingFallsWithoutDeclaration(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        helper.assertTrue(SpaceApi.of(server).isEmpty(), "the engine gives its services while asleep");
        int[] spawned = new int[1];
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MeteorSpawnEvent.class,
                event -> spawned[0]++);
        // Assez pour qu'un moteur éveillé ait fait passer tous ses passages.
        helper.runAfterDelay(200, () -> {
            for (ServerLevel level : server.getAllLevels()) {
                for (Entity entity : level.getAllEntities()) {
                    helper.assertTrue(!entity.getTags().contains("eriniumspace_meteor"), "a meteor block at "
                            + entity.blockPosition());
                }
            }
            helper.assertTrue(spawned[0] == 0, spawned[0] + " meteors spawned");
            helper.succeed();
        });
    }
}
