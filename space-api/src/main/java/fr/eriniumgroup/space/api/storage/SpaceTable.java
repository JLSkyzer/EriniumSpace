package fr.eriniumgroup.space.api.storage;

import java.util.Optional;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;

/** Une table d'un mod. Les valeurs sont copiées à l'entrée comme à la sortie. */
public interface SpaceTable {

    /**
     * {@return la valeur, vide si la clé n'existe pas}
     *
     * @param key la clé
     */
    Optional<CompoundTag> get(String key);

    /**
     * Écrit une valeur. Elle se relit aussitôt ; elle atteint le disque plus tard.
     *
     * @param key   la clé
     * @param value la valeur
     */
    void put(String key, CompoundTag value);

    /**
     * Retire une clé.
     *
     * @param key la clé
     */
    void remove(String key);

    /** {@return toutes les clés} */
    Set<String> keys();
}
