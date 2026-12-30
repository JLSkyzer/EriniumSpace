package fr.eriniumgroup.space.api.structures;

import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Un bloc qu'un travail de construction lit ou écrit, tel que le voit un {@link StructureProcessor}.
 *
 * @param state son état
 * @param data  les données de son bloc-entité (avec leur type, sans leur place), ou {@code null}
 */
public record StructureBlock(BlockState state, @Nullable CompoundTag data) {
    /**
     * Vérifie que l'état est là.
     *
     * @param state son état
     * @param data  ses données, ou {@code null}
     */
    public StructureBlock {
        Objects.requireNonNull(state, "state");
    }
}
