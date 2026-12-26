package fr.eriniumgroup.space.core.blueprint;

import java.util.Arrays;
import java.util.Objects;

/**
 * Une entité d'un plan : où elle est et ce que le jeu en a écrit.
 *
 * @param x   sa place dans le plan, en blocs depuis son coin de plus petites coordonnées (fractions comprises)
 * @param y   idem
 * @param z   idem
 * @param nbt ses données, opaques pour ce paquet ; copiées, {@value Blueprint#MAX_NBT} octets au plus
 */
public record EntityData(double x, double y, double z, byte[] nbt) {
    /**
     * Copie les données.
     *
     * @param x   sa place en x
     * @param y   sa place en y
     * @param z   sa place en z
     * @param nbt ses données
     * @throws IllegalArgumentException si une coordonnée n'est pas un nombre fini ou si les données sont trop longues
     */
    public EntityData {
        Objects.requireNonNull(nbt, "nbt");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("an entity stands at a finite place, got " + x + ", " + y + ", " + z);
        }
        if (nbt.length > Blueprint.MAX_NBT) {
            throw new IllegalArgumentException("entity data of " + nbt.length + " bytes, at most " + Blueprint.MAX_NBT);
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
        return other instanceof EntityData that && Double.compare(x, that.x) == 0 && Double.compare(y, that.y) == 0
                && Double.compare(z, that.z) == 0 && Arrays.equals(nbt, that.nbt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(x, y, z) * 31 + Arrays.hashCode(nbt);
    }

    @Override
    public String toString() {
        return "EntityData[" + x + ", " + y + ", " + z + ", " + nbt.length + " bytes]";
    }
}
