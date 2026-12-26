package fr.eriniumgroup.space.core.blueprint;

import java.util.Arrays;
import java.util.Objects;

/**
 * Les données d'un bloc d'un plan (un coffre et son contenu, un panneau et son texte), telles que le jeu les écrit.
 *
 * @param index la place du bloc dans le plan ({@link Blueprint#index})
 * @param nbt   les données, opaques pour ce paquet ; copiées, {@value Blueprint#MAX_NBT} octets au plus
 */
public record BlockData(int index, byte[] nbt) {
    /**
     * Copie les données.
     *
     * @param index la place du bloc dans le plan
     * @param nbt   les données
     * @throws IllegalArgumentException si la place est négative ou les données trop longues
     */
    public BlockData {
        Objects.requireNonNull(nbt, "nbt");
        if (index < 0) {
            throw new IllegalArgumentException("a block index is not negative, got " + index);
        }
        if (nbt.length > Blueprint.MAX_NBT) {
            throw new IllegalArgumentException("block data of " + nbt.length + " bytes, at most " + Blueprint.MAX_NBT);
        }
        nbt = nbt.clone();
    }

    /** {@return une copie des données} */
    @Override
    public byte[] nbt() {
        return nbt.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof BlockData that && index == that.index && Arrays.equals(nbt, that.nbt);
    }

    @Override
    public int hashCode() {
        return 31 * index + Arrays.hashCode(nbt);
    }

    @Override
    public String toString() {
        return "BlockData[index=" + index + ", " + nbt.length + " bytes]";
    }
}
