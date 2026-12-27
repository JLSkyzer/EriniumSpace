package fr.eriniumgroup.space.example.gametest;

import java.util.Collection;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Copied from the engine's own tests (the example cannot see them): the example's tests wait the same way.
 *
 * <p>Attendre que des chunks soient chargés, avec leurs entités, et qu'ils tournent.
 *
 * <p>Le serveur d'essais enchaîne ses ticks sans pause (quelques millisecondes chacun quand rien ne se passe), alors que
 * charger un chunk prend du temps réel, qui dépend de la machine et de ce qui y tourne en même temps : une attente comptée
 * en ticks, même longue, tombe de temps en temps au démarrage à froid. Ici chaque tick d'attente qui échoue dure au moins
 * {@link #PACE_MILLIS} de temps réel, passé à faire avancer le chargement des chunks : la limite d'un essai
 * ({@code timeoutTicks}) devient une limite de temps réel, celle d'un vrai serveur à vingt ticks par seconde.
 */
public final class Chunks {
    /** Temps réel qu'un tick d'attente laisse au chargement des chunks, comme un tick d'un serveur qui ne se presse pas. */
    static final long PACE_MILLIS = 50;

    private Chunks() {
    }

    /** Vrai si le chunk de cette place est chargé, tourne, et a ses entités. */
    public static boolean ready(ServerLevel level, BlockPos at) {
        return level.isPositionEntityTicking(at) && level.areEntitiesLoaded(ChunkPos.asLong(at));
    }

    static boolean ready(ServerLevel level, Collection<BlockPos> at) {
        return at.stream().allMatch(place -> ready(level, place));
    }

    /** Ce qu'il faut pour comprendre un chunk qui n'arrive pas : chargé, entités, tourne. */
    static String describe(ServerLevel level, BlockPos at) {
        return at + " loaded " + level.hasChunkAt(at) + ", entities "
                + level.areEntitiesLoaded(ChunkPos.asLong(at)) + ", ticking " + level.isPositionEntityTicking(at);
    }

    /**
     * Laisse {@link #PACE_MILLIS} de temps réel au chargement des chunks (et aux tâches du serveur) : une attente dont la
     * condition dépend du temps réel (un chunk qui se charge, une échéance) l'appelle quand elle échoue, sans quoi les
     * ticks d'essai, qui s'enchaînent sans pause, consomment la limite de l'essai en quelques millisecondes.
     *
     * @param server le serveur
     */
    public static void pace(net.minecraft.server.MinecraftServer server) {
        long end = System.nanoTime() + PACE_MILLIS * 1_000_000;
        while (System.nanoTime() < end) {
            boolean worked = false;
            for (ServerLevel each : server.getAllLevels()) {
                worked |= each.getChunkSource().pollTask();
            }
            if (!worked) {
                LockSupport.parkNanos(200_000);
            }
        }
    }

    /** Une attente de chunks, appelée à chaque tick par {@code thenWaitUntil}. */
    static final class Await {
        private final GameTestHelper helper;
        private long since;
        private int firstTick;

        Await(GameTestHelper helper) {
            this.helper = helper;
        }

        /**
         * Rend la main quand tous ces endroits sont prêts. Sinon laisse {@link #PACE_MILLIS} de temps réel au
         * chargement, puis fait échouer l'essai pour ce tick, que l'attente rejouera.
         */
        void until(ServerLevel level, Collection<BlockPos> at) {
            if (since == 0) {
                since = System.nanoTime();
                firstTick = level.getServer().getTickCount();
            }
            if (!ready(level, at)) {
                pause(level, at);
            }
            if (!ready(level, at)) {
                BlockPos missing = at.stream().filter(place -> !ready(level, place)).findFirst().orElseThrow();
                helper.fail("chunk not loaded yet after " + (System.nanoTime() - since) / 1_000_000 + " ms and "
                        + (level.getServer().getTickCount() - firstTick) + " ticks: " + describe(level, missing));
            }
        }

        /** Fait avancer le chargement des chunks, au plus un tick réel, moins s'ils sont prêts avant. */
        private static void pause(ServerLevel level, Collection<BlockPos> at) {
            long end = System.nanoTime() + PACE_MILLIS * 1_000_000;
            while (System.nanoTime() < end && !ready(level, at)) {
                boolean worked = false;
                for (ServerLevel each : level.getServer().getAllLevels()) {
                    worked |= each.getChunkSource().pollTask();
                }
                if (!worked) {
                    LockSupport.parkNanos(200_000);
                }
            }
        }
    }
}
