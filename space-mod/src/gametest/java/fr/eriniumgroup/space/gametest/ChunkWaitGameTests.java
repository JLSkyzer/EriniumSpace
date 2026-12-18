package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * L'attente des chunks se compte en temps réel : un chunk qui arrive après une seconde et demie est attendu, même si le
 * serveur d'essais a enchaîné des dizaines de ticks entre-temps (il ne se met pas en pause entre deux ticks).
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ChunkWaitGameTests {
    /** Un coin du monde que personne n'utilise, assez loin pour qu'aucun chunk n'y soit déjà tenu. */
    private static final BlockPos FAR = new BlockPos(-40_000, 100, 40_000);
    private static final long DELAY_MILLIS = 1500;

    /**
     * La demande des chunks n'est faite qu'après un délai réel, depuis un autre fil : un essai qui compte en ticks (60 au
     * plus) n'attend pas si le serveur tourne vite, un essai qui compte en temps attend.
     */
    @GameTest(template = "empty", batch = "chunkWait", timeoutTicks = 60)
    public static void aChunkAskedLateIsWaitedForOnTheWallClock(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = new ChunkPos(FAR);
        Chunks.Await wait = new Chunks.Await(helper);
        long[] started = new long[1];
        int[] ticks = new int[1];
        helper.startSequence()
                .thenExecute(() -> {
                    started[0] = System.currentTimeMillis();
                    ticks[0] = level.getServer().getTickCount();
                    Util.backgroundExecutor().execute(() -> {
                        try {
                            Thread.sleep(DELAY_MILLIS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        level.getServer().execute(() -> level.setChunkForced(chunk.x, chunk.z, true));
                    });
                })
                .thenWaitUntil(() -> wait.until(level, List.of(FAR)))
                .thenExecute(() -> {
                    long millis = System.currentTimeMillis() - started[0];
                    EriniumSpace.LOGGER.info("[chunk-wait] ready after {} ms and {} ticks", millis,
                            level.getServer().getTickCount() - ticks[0]);
                    level.setChunkForced(chunk.x, chunk.z, false);
                    helper.assertTrue(millis >= DELAY_MILLIS - 50, "ready before it was asked for: " + millis + " ms");
                })
                .thenSucceed();
    }
}
