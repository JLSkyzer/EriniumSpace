package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** La dimension spatiale, vide. Ses altitudes n'ont aucun sens astronomique. */
public final class SpaceDimension {
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "space"));
    static final int DECK_Y = 64;

    private SpaceDimension() {
    }

    /** Un petit pont d'observation là où il n'y a rien, pour ne pas tomber dans le vide. */
    static void buildDeck(ServerLevel level, BlockPos center, int radius) {
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                BlockPos pos = center.offset(x, 0, z);
                if (level.getBlockState(pos).isAir()) {
                    boolean edge = Math.abs(x) == radius || Math.abs(z) == radius;
                    level.setBlockAndUpdate(pos, edge ? Blocks.SEA_LANTERN.defaultBlockState()
                            : Blocks.SMOOTH_STONE.defaultBlockState());
                }
            }
        }
    }
}
