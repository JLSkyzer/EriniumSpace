package fr.eriniumgroup.space.api.environment;

import java.util.Collection;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

/** L'air autour d'un bloc, tel qu'un balayage vient de le trouver. Immuable. */
public interface Volume {

    /** {@return {@code true} si cet air n'a pas d'issue et tient dans la limite {@code environment.volume.maxBlocks}} */
    boolean sealed();

    /** {@return le nombre de blocs trouvés ; au-delà de la limite, le balayage s'arrête à elle} */
    int blocks();

    /** {@return les blocs trouvés, dans l'ordre du balayage} */
    Collection<BlockPos> cells();

    /**
     * {@return par où l'air s'échappe, vide si le volume est étanche} Les premiers blocs à ciel ouvert, hors du monde ou
     * dans un chunk non chargé que le balayage atteint, ou le premier bloc au-delà de la limite ; 32 au plus.
     */
    List<BlockPos> leaks();

    /** {@return la boîte des blocs trouvés} */
    AABB bounds();
}
