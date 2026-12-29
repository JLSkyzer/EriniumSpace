package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.example.common.Air;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * L'habitat : une petite pièce close de fer et de verre autour du joueur, que le moteur pressurise comme un volume
 * étanche. Un mur cassé, l'air s'en va ; refermé, il revient.
 */
public final class Habitats {
    /** La demi-largeur intérieure, et la hauteur intérieure. */
    private static final int HALF = 1;
    private static final int HEIGHT = 3;

    private Habitats() {
    }

    /**
     * Bâtit la pièce autour de ce joueur et la pressurise.
     *
     * @return le volume étanche
     * @throws IllegalArgumentException si la place n'est pas libre ou qu'une région la protège
     */
    public static Zone build(ServerPlayer player, SpaceService space) {
        ServerLevel level = player.serverLevel();
        BlockPos floor = player.blockPosition();
        if (floor.getY() - 1 < level.getMinBuildHeight() || floor.getY() + HEIGHT >= level.getMaxBuildHeight()) {
            throw new IllegalArgumentException("no room for a habitat at this height");
        }
        int reach = HALF + 1;
        BlockPos from = floor.offset(-reach, -1, -reach);
        BlockPos to = floor.offset(reach, HEIGHT, reach);
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (!space.regions().allAt(level, pos).isEmpty()) {
                throw new IllegalArgumentException("a protected area is in the way of the habitat");
            }
            // Le plancher remplace le sol ; au-dessus, on ne démolit rien.
            if (pos.getY() >= floor.getY() && !level.getBlockState(pos).canBeReplaced()) {
                throw new IllegalArgumentException("no room for a habitat here: clear the place first");
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            int x = Math.abs(pos.getX() - floor.getX());
            int z = Math.abs(pos.getZ() - floor.getZ());
            int y = pos.getY() - floor.getY();
            level.setBlockAndUpdate(pos, state(x, y, z));
        }
        return space.volumes().pressurize(level, floor, Air.indoors(Environment.builder()).build());
    }

    private static BlockState state(int x, int y, int z) {
        int wall = HALF + 1;
        boolean shell = x == wall || z == wall || y < 0 || y == HEIGHT;
        if (!shell) {
            return Blocks.AIR.defaultBlockState();
        }
        if (y == HEIGHT && x == 0 && z == 0) {
            return Blocks.SEA_LANTERN.defaultBlockState();
        }
        boolean window = y == 1 && (x == wall && z == 0 || z == wall && x == 0);
        return window ? Blocks.GLASS.defaultBlockState() : Blocks.IRON_BLOCK.defaultBlockState();
    }
}
