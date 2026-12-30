package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Un mod peut remplacer l'objet section d'un chunk ({@code getSections()[i] = …}) : écrire dans un tableau Java ne passe par
 * aucune méthode. Les sections de chaque chunk chargé sont donc comparées à la fin du tick à celles d'avant ; quand l'une a
 * changé d'objet, ce qu'elle change dans une région qui surveille les changements des mods est jugé comme une écriture
 * directe, et ce qui est refusé est remis. La section nouvelle est suivie à son tour.
 *
 * <p>Seulement quand un type de région déclaré surveille ; le coût est d'une comparaison par section chargée et par tick.
 * L'auteur n'est pas connu à ce moment : l'événement le dit {@value #AUTHOR}. Entre le remplacement et la fin du tick, la
 * section du mod est celle du monde.
 */
final class SectionWatch {
    /** L'auteur d'un remplacement de section. */
    static final String AUTHOR = "unknown";

    private final Map<LevelChunk, LevelChunkSection[]> seen = new IdentityHashMap<>();
    private boolean watching;
    private long nanos;

    /** Avant le premier chunk d'un serveur, et à son arrêt. */
    void arm(boolean value) {
        watching = value;
        seen.clear();
    }

    void loaded(LevelChunk chunk) {
        if (watching) {
            seen.put(chunk, chunk.getSections().clone());
        }
    }

    void unloaded(LevelChunk chunk) {
        if (watching) {
            seen.remove(chunk);
        }
    }

    /** Un monde se ferme : aucun de ses chunks n'est plus gardé. */
    void closed(ServerLevel level) {
        seen.keySet().removeIf(chunk -> chunk.getLevel() == level);
    }

    /** La fin d'un tick. */
    void tick(SpaceServer space) {
        long start = System.nanoTime();
        seen.forEach((chunk, before) -> {
            LevelChunkSection[] now = chunk.getSections();
            for (int i = 0; i < before.length; i++) {
                if (now[i] != before[i]) {
                    LevelChunkSection old = before[i];
                    before[i] = now[i];
                    replaced(space, chunk, i, old, now[i]);
                }
            }
        });
        nanos = System.nanoTime() - start;
    }

    /** {@return les chunks surveillés et la durée de la dernière comparaison, en nanosecondes} */
    long[] cost() {
        return new long[] {seen.size(), nanos};
    }

    private static void replaced(SpaceServer space, LevelChunk chunk, int index, LevelChunkSection old,
            LevelChunkSection now) {
        if (!(chunk.getLevel() instanceof ServerLevel level)) {
            return;
        }
        SpaceServer.guard("replaced chunk section " + chunk.getPos(), () -> {
            int minY = level.getSectionYFromSectionIndex(index) << 4;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState was = old.getBlockState(x, y, z);
                        BlockState is = now.getBlockState(x, y, z);
                        if (was == is) {
                            continue;
                        }
                        pos.set(chunk.getPos().getMinBlockX() + x, minY + y, chunk.getPos().getMinBlockZ() + z);
                        if (BlockGuard.allowsReplaced(space, level, pos.immutable(), was, is)) {
                            continue;
                        }
                        int cellX = x;
                        int cellY = y;
                        int cellZ = z;
                        // La section n'est pas encore suivie : la remise n'est pas jugée.
                        BlockGuard.trusted(() -> now.setBlockState(cellX, cellY, cellZ, was, false));
                        chunk.setUnsaved(true);
                        level.getChunkSource().blockChanged(pos);
                        level.getChunkSource().getLightEngine().checkBlock(pos);
                    }
                }
            }
        });
        BlockGuard.follow(level, chunk);
        EriniumSpace.LOGGER.debug("A chunk section was replaced at {} {}", chunk.getPos(), index);
    }
}
