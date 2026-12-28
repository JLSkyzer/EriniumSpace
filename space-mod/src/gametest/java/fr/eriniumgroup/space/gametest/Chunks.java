package fr.eriniumgroup.space.gametest;

import java.util.Collection;
import java.util.function.BooleanSupplier;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Attendre que des chunks soient chargés, avec leurs entités, et qu'ils tournent.
 *
 * <p>Le serveur d'essais enchaîne ses ticks sans pause (quelques millisecondes chacun quand rien ne se passe), alors que
 * charger un chunk prend du temps réel, qui dépend de la machine et de ce qui y tourne en même temps : une attente comptée
 * en ticks, même longue, tombe de temps en temps au démarrage à froid. Ici chaque tick d'attente qui échoue dure au moins
 * {@link #PACE_MILLIS} de temps réel, passé à faire avancer le chargement des chunks : la limite d'un essai
 * ({@code timeoutTicks}) devient une limite de temps réel, celle d'un vrai serveur à vingt ticks par seconde.
 */
final class Chunks {
    /** Temps réel qu'un tick d'attente laisse au chargement des chunks, comme un tick d'un serveur qui ne se presse pas. */
    static final long PACE_MILLIS = 50;

    private Chunks() {
    }

    /** Laisse un tick réel au chargement des chunks, comme un serveur à vingt ticks par seconde. */
    static void pace(ServerLevel level) {
        Await.pause(level, () -> false);
    }

    /** Vrai si le chunk de cette place est chargé, tourne, et a ses entités. */
    static boolean ready(ServerLevel level, BlockPos at) {
        return level.isPositionEntityTicking(at) && level.areEntitiesLoaded(ChunkPos.asLong(at));
    }

    static boolean ready(ServerLevel level, Collection<BlockPos> at) {
        return at.stream().allMatch(place -> ready(level, place));
    }

    /** Vrai si ce chunk est chargé (à son statut final), qu'il tourne ou non. */
    static boolean loaded(ServerLevel level, ChunkPos at) {
        return level.getChunkSource().hasChunk(at.x, at.z);
    }

    /** Ce qu'il faut pour comprendre un chunk qui n'arrive pas : chargé, entités, tourne. */
    static String describe(ServerLevel level, BlockPos at) {
        return at + " loaded " + level.hasChunkAt(at) + ", entities "
                + level.areEntitiesLoaded(ChunkPos.asLong(at)) + ", ticking " + level.isPositionEntityTicking(at);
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

        /**
         * Comme {@link #until}, pour des chunks seulement <b>chargés</b> : une prise qui ne tourne pas ne les fait pas
         * tourner.
         */
        void untilLoaded(ServerLevel level, Collection<ChunkPos> chunks) {
            if (since == 0) {
                since = System.nanoTime();
                firstTick = level.getServer().getTickCount();
            }
            BooleanSupplier ready = () -> chunks.stream().allMatch(chunk -> loaded(level, chunk));
            if (!ready.getAsBoolean()) {
                pause(level, ready);
            }
            if (!ready.getAsBoolean()) {
                ChunkPos missing = chunks.stream().filter(chunk -> !loaded(level, chunk)).findFirst().orElseThrow();
                helper.fail("chunk not loaded yet after " + (System.nanoTime() - since) / 1_000_000 + " ms and "
                        + (level.getServer().getTickCount() - firstTick) + " ticks: " + missing);
            }
        }

        /** Fait avancer le chargement des chunks, au plus un tick réel, moins s'ils sont prêts avant. */
        private static void pause(ServerLevel level, Collection<BlockPos> at) {
            pause(level, () -> ready(level, at));
        }

        private static void pause(ServerLevel level, BooleanSupplier ready) {
            long end = System.nanoTime() + PACE_MILLIS * 1_000_000;
            while (System.nanoTime() < end && !ready.getAsBoolean()) {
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
