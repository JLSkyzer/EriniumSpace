package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.Util;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Une machine chargée, sur demande, pour rejouer un essai qui ne tombe que pendant le build d'un autre projet. Sans ces
 * propriétés, rien n'est changé. Rien ne brûle de processeur : tout se fait en dormant.
 *
 * <p>{@code -Pslow=<ms>} ({@code eriniumspace.slow}) : chaque tick dure au moins ce temps. Au-delà de 50, le serveur prend
 * du retard sans cesse, et {@code haveTime} est faux : Minecraft remet alors à plus tard le déchargement des chunks.
 *
 * <p>{@code -Pstarve=<ms>} ({@code eriniumspace.starve}) : les fils qui chargent et enregistrent les chunks sont occupés, chaque
 * fois jusqu'à ce temps, tiré au hasard : les chunks et leurs entités arrivent tard, et dans un autre ordre.
 */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID)
public final class SlowServer {
    private static final long SLOW = Long.getLong("eriniumspace.slow", 0) * 1_000_000;
    private static final long STARVE = Long.getLong("eriniumspace.starve", 0) * 1_000_000;
    private static final AtomicInteger BUSY = new AtomicInteger();
    private static final AtomicInteger BUSY_DISK = new AtomicInteger();
    private static long started;

    private SlowServer() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            started = System.nanoTime();
            if (STARVE > 0) {
                int threads = Util.backgroundExecutor() instanceof ForkJoinPool pool ? pool.getParallelism() : 1;
                starve(Util.backgroundExecutor(), BUSY, threads);
                starve(Util.ioPool(), BUSY_DISK, 1);
            }
            return;
        }
        if (SLOW > 0) {
            sleep(started + SLOW);
        }
    }

    private static void starve(ExecutorService pool, AtomicInteger busy, int threads) {
        while (busy.get() < threads) {
            busy.incrementAndGet();
            pool.execute(() -> {
                sleep(System.nanoTime() + ThreadLocalRandom.current().nextLong(STARVE + 1));
                busy.decrementAndGet();
            });
        }
    }

    private static void sleep(long until) {
        for (long left = until - System.nanoTime(); left > 0; left = until - System.nanoTime()) {
            LockSupport.parkNanos(left);
        }
    }
}
