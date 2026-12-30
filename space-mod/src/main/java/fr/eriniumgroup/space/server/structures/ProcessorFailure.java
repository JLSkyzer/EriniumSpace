package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.api.structures.StructureBlock;
import fr.eriniumgroup.space.api.structures.StructureProcessor;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** Le traitement d'un mod qui lève : le travail échoue en le disant, au lieu de laisser une place de côté. */
final class ProcessorFailure extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    private ProcessorFailure(RuntimeException cause) {
        super("the processor of the job failed: " + cause, cause);
    }

    static Optional<StructureBlock> guard(StructureProcessor processor, BlockPos pos, StructureBlock block) {
        try {
            return Objects.requireNonNull(processor.block(pos, block), "block");
        } catch (RuntimeException e) {
            throw new ProcessorFailure(e);
        }
    }

    static Optional<CompoundTag> guard(StructureProcessor processor, CompoundTag data) {
        try {
            return Objects.requireNonNull(processor.entity(data), "entity");
        } catch (RuntimeException e) {
            throw new ProcessorFailure(e);
        }
    }
}
