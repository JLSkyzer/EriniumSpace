package fr.eriniumgroup.space.api.structures;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/**
 * Ce qu'un mod fait de chaque bloc et de chaque entité d'une capture, d'une pose ou d'un déplacement : le garder, le changer
 * ou le laisser de côté. Appelé sur le fil du serveur, à mesure que le travail avance. S'il lève, le travail échoue (et une
 * pose ou un déplacement est défait). Il ne doit rien écrire lui-même dans la zone, qui est verrouillée.
 *
 * <p>Ce qu'il rend de vide : en capture, la place reste vide dans le plan et l'entité n'y est pas ; en pose, la place reste
 * comme elle est et l'entité n'est pas créée ; en déplacement, le bloc ou l'entité <b>reste à la source</b>. Un bloc ou une
 * entité que le serveur ne connaît pas (mod absent) ne lui est pas présenté.
 */
public interface StructureProcessor {
    /**
     * {@return le bloc à garder, ou rien}
     *
     * @param pos   la place du monde : lue (capture), ou sur le point d'être écrite (pose, déplacement)
     * @param block le bloc, déjà retourné et tourné pour une pose ou un déplacement ; ses données sont une copie
     */
    default Optional<StructureBlock> block(BlockPos pos, StructureBlock block) {
        return Optional.of(block);
    }

    /**
     * {@return les données de l'entité à garder, ou rien} Elles sont celles de Minecraft ({@code id} compris), sans place ni
     * identité : la place vient du travail.
     *
     * @param data les données, une copie
     */
    default Optional<CompoundTag> entity(CompoundTag data) {
        return Optional.of(data);
    }
}
