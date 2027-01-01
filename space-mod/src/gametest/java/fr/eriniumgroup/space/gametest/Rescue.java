package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.mixin.ServerLevelAccessor;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.List;
import java.util.Queue;
import java.util.stream.Stream;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.ChunkEntities;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;

/**
 * Veille sur un serveur qu'un essai pourrait figer. {@code PersistentEntitySectionManager.saveAll} attend sans fin un morceau
 * qui porte une entité en mémoire et dont les entités du disque ne se lisent pas : resté {@link #SECONDS} secondes dans cet
 * appel, le serveur reçoit d'un autre fil la lecture qui manque (rien), et en sort. Un essai qui échoue avant
 * {@link #close()} laisse le veilleur en place : l'arrêt du serveur d'essai, qui passe par le même appel, finit aussi.
 */
public final class Rescue implements AutoCloseable {
    public static final int SECONDS = 5;
    private volatile boolean needed;
    private volatile boolean closed;

    public Rescue(ServerLevel level, ChunkPos at) {
        Thread server = level.getServer().getRunningThread();
        Thread watch = new Thread(() -> {
            int looks = 0;
            while (!closed) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    return;
                }
                looks = Stream.of(server.getStackTrace()).anyMatch(call -> call.getMethodName().equals("saveAll")
                        && call.getClassName().equals(PersistentEntitySectionManager.class.getName())) ? looks + 1 : 0;
                if (looks >= SECONDS * 10) {
                    looks = 0;
                    needed = true;
                    // L'essai le dira aussi, mais un journal d'essai ne garde que son dernier échec.
                    EriniumSpace.LOGGER.error("Test rescue: the server stayed {} s in the full save of {}, it is freed by hand",
                            SECONDS, level.dimension().location());
                    // Le veilleur reste : une entité qui renaît peut l'y remettre.
                    answer(level, at);
                }
            }
        }, "eriniumspace test rescue");
        watch.setDaemon(true);
        watch.start();
    }

    /** Là où le fil de lecture dépose les entités qu'il a lues. */
    @SuppressWarnings("unchecked")
    private static Queue<ChunkEntities<?>> inbox(ServerLevel level) {
        return (Queue<ChunkEntities<?>>) field(level, "loadingInbox");
    }

    private static Object field(ServerLevel level, String name) {
        try {
            return Chunks.read(PersistentEntitySectionManager.class, ((ServerLevelAccessor) level).eriniumspace$entities(), name);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Pose une entité que Minecraft ne saura pas écrire : celles que le disque garde de ce morceau ne se lisent pas. */
    public static ArmorStand strand(ServerLevel level, ChunkPos at) {
        StoredChunk.scribble(level, at);
        ArmorStand stand = new ArmorStand(level, at.getMiddleBlockX() + 0.5, 100, at.getMiddleBlockZ() + 0.5);
        stand.setNoGravity(true);
        level.addFreshEntity(stand);
        return stand;
    }

    /** Les entités de ce morceau n'arrivent plus, comme si leur lecture avait échoué, jusqu'à {@link #answer}. */
    @SuppressWarnings("unchecked")
    static void silence(ServerLevel level, ChunkPos at) {
        Long2ObjectMap<Enum<?>> reads = (Long2ObjectMap<Enum<?>>) field(level, "chunkLoadStatuses");
        reads.put(at.toLong(), Stream.of(reads.defaultReturnValue().getDeclaringClass().getEnumConstants())
                .filter(status -> status.name().equals("PENDING")).findFirst().orElseThrow());
    }

    /** Elles arrivent : il n'y en avait pas. */
    static void answer(ServerLevel level, ChunkPos at) {
        inbox(level).add(new ChunkEntities<>(at, List.of()));
    }

    /** Vrai si le serveur ne serait pas sorti seul de sa sauvegarde. */
    public boolean needed() {
        return needed;
    }

    @Override
    public void close() {
        closed = true;
    }
}
