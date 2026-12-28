package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.environment.AirtightRule;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.environment.VolumeScan;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * La grille du balayage dans un monde. Rien n'est jamais chargé : l'air passe vers un bloc d'un chunk absent, qui compte
 * comme le dehors, comme un bloc à ciel ouvert ou hors des hauteurs du monde.
 */
final class MinecraftAirtight implements fr.eriniumgroup.space.core.environment.AirtightRule {
    private final ServerLevel level;
    private final List<AirtightRule> rules;
    private final BiConsumer<Id, Throwable> onError;

    /** @param rules les règles des mods, la première qui juge un bloc d'abord */
    MinecraftAirtight(ServerLevel level, List<AirtightRule> rules, BiConsumer<Id, Throwable> onError) {
        this.level = level;
        this.rules = rules;
        this.onError = onError;
    }

    @Override
    public boolean isAirtight(int x, int y, int z, VolumeScan.Face face) {
        return loaded(x, z) && isAirtight(new BlockPos(x, y, z), direction(face));
    }

    private boolean isAirtight(BlockPos pos, Direction face) {
        BlockState state = level.getBlockState(pos);
        for (AirtightRule rule : rules) {
            try {
                if (rule.applies(level, pos, state)) {
                    return rule.isAirtight(level, pos, face);
                }
            } catch (RuntimeException | LinkageError error) {
                onError.accept(rule.id(), error);
                break;
            }
        }
        return AirtightRule.fullFace(level, pos, face);
    }

    /** Vrai si ce bloc, chargé, retient l'air par toutes ses faces : aucun air n'y commence. */
    boolean full(BlockPos pos) {
        if (!loaded(pos.getX(), pos.getZ())) {
            return false;
        }
        for (Direction face : Direction.values()) {
            if (!isAirtight(pos, face)) {
                return false;
            }
        }
        return true;
    }

    /** Vrai si ce bloc est déjà le dehors : à ciel ouvert, hors des hauteurs du monde, ou pas chargé. */
    boolean outside(VolumeScan.Cell cell) {
        return cell.y() < level.getMinBuildHeight() || cell.y() >= level.getMaxBuildHeight()
                || !loaded(cell.x(), cell.z())
                || cell.y() >= level.getHeight(Heightmap.Types.WORLD_SURFACE, cell.x(), cell.z());
    }

    private boolean loaded(int x, int z) {
        return level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null;
    }

    private static Direction direction(VolumeScan.Face face) {
        return switch (face) {
            case DOWN -> Direction.DOWN;
            case UP -> Direction.UP;
            case NORTH -> Direction.NORTH;
            case SOUTH -> Direction.SOUTH;
            case WEST -> Direction.WEST;
            case EAST -> Direction.EAST;
        };
    }
}
