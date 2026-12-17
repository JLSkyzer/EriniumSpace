package fr.eriniumgroup.space.server;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Le pas de tir d'atterrissage d'une dimension, retenu avec elle. Un pas de tir qu'un joueur pose ailleurs n'est
 * jamais pris pour lui.
 */
final class LandingSite extends SavedData {
    private static final String NAME = "eriniumspace_landing_pad";

    private final BlockPos pad;

    private LandingSite(BlockPos pad) {
        this.pad = pad;
    }

    private static LandingSite load(CompoundTag tag) {
        return new LandingSite(BlockPos.of(tag.getLong("pad")));
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putLong("pad", pad.asLong());
        return tag;
    }

    @Nullable
    static BlockPos of(ServerLevel level) {
        LandingSite site = level.getDataStorage().get(LandingSite::load, NAME);
        return site == null ? null : site.pad;
    }

    static void set(ServerLevel level, BlockPos pad) {
        LandingSite site = new LandingSite(pad);
        site.setDirty();
        level.getDataStorage().set(NAME, site);
    }

    /** Le volume où l'on ne casse, ne pose et ne pousse rien : 5 par 5, du socle à trois blocs au-dessus. */
    static boolean guards(LevelAccessor level, BlockPos pos) {
        if (!(level instanceof ServerLevel world)) {
            return false;
        }
        BlockPos pad = of(world);
        return pad != null && Math.abs(pos.getX() - pad.getX()) <= 2 && Math.abs(pos.getZ() - pad.getZ()) <= 2
                && pos.getY() >= pad.getY() - 1 && pos.getY() <= pad.getY() + 3;
    }
}
