package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.example.content.ExampleContent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Où poser un joueur et son pas de tir : jamais dans un mur, la lave ou le vide quand une autre place existe. */
final class Arrival {
    private Arrival() {
    }

    private static boolean hazard(BlockState state) {
        return !state.getFluidState().isEmpty() || state.is(BlockTags.FIRE) || state.is(BlockTags.CAMPFIRES)
                || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POWDER_SNOW);
    }

    private static boolean room(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getCollisionShape(level, pos).isEmpty() && !hazard(state);
    }

    private static boolean safe(ServerLevel level, BlockPos pos) {
        BlockState floor = level.getBlockState(pos.below());
        return room(level, pos) && room(level, pos.above()) && !floor.getCollisionShape(level, pos.below()).isEmpty()
                && !hazard(floor);
    }

    private static Vec3 standing(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    /** {@code preferred} s'il est sûr, sinon la place sûre la plus proche de {@code around}, sinon {@code otherwise}. */
    static Vec3 near(ServerLevel level, BlockPos preferred, BlockPos around, Vec3 otherwise) {
        level.getChunkAt(around);
        if (safe(level, preferred)) {
            return standing(preferred);
        }
        for (int r = 1; r <= 3; r++) {
            for (int dy : new int[] {0, 1, -1}) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        BlockPos pos = around.offset(dx, dy, dz);
                        if (Math.max(Math.abs(dx), Math.abs(dz)) == r && safe(level, pos)) {
                            return standing(pos);
                        }
                    }
                }
            }
        }
        return otherwise;
    }

    /** À côté d'un pas de tir ; à défaut, debout dessus, ou juste au-dessus de ce qui le recouvre. */
    static Vec3 byPad(ServerLevel level, BlockPos pad) {
        level.getChunkAt(pad);
        BlockPos up = pad.above();
        while (up.getY() < level.getMaxBuildHeight() && !(room(level, up) && room(level, up.above()))) {
            up = up.above();
        }
        Vec3 onTop = new Vec3(pad.getX() + 0.5, up.getY() == pad.getY() + 1 ? pad.getY() + 0.5 : up.getY(),
                pad.getZ() + 0.5);
        return near(level, pad.east(), pad, onTop);
    }

    /**
     * Remet un pas de tir disparu à sa place, sans rien détruire : si un bloc l'occupe, il va au premier emplacement
     * libre au-dessus.
     */
    static BlockPos restorePad(ServerLevel level, BlockPos pad) {
        level.getChunkAt(pad);
        BlockPos at = pad;
        while (at.getY() < level.getMaxBuildHeight() - 1) {
            BlockState state = level.getBlockState(at);
            if (state.is(ExampleContent.LAUNCH_PAD.get())) {
                return at;
            }
            if (state.canBeReplaced() && state.getFluidState().isEmpty()) {
                break;
            }
            at = at.above();
        }
        level.setBlockAndUpdate(at, ExampleContent.LAUNCH_PAD.get().defaultBlockState());
        return at;
    }
}
