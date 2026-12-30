package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;

/**
 * Une région à créer. Donner sa place ({@link #inSpace} ou {@link #at}), puis {@link #create}. Ne sert qu'une fois.
 */
public interface RegionRequest {

    /**
     * {@return cette demande} La région prend des parcelles libres et contiguës d'un espace de parcelles.
     *
     * @param space  l'espace de parcelles, déclaré par un data pack
     * @param cellsX nombre de parcelles en x
     * @param cellsZ nombre de parcelles en z
     */
    RegionRequest inSpace(Id space, int cellsX, int cellsZ);

    /**
     * {@return cette demande} La région reprend les parcelles gardées d'une région disparue
     * ({@link CellRelease#RESERVE}), avec ce qui y est resté. Elles ne sont plus gardées une fois la région créée.
     *
     * @param formerRegion la région disparue
     */
    RegionRequest inReserved(UUID formerRegion);

    /**
     * {@return cette demande} La région prend ces boîtes d'une dimension quelconque.
     *
     * @param dimension la dimension
     * @param boxes     les boîtes
     */
    RegionRequest at(Id dimension, List<Box> boxes);

    /**
     * {@return cette demande}
     *
     * @param owner le propriétaire, {@code null} pour aucun
     */
    RegionRequest owner(@Nullable Owner owner);

    /**
     * {@return cette demande}
     *
     * @param name le nom
     */
    RegionRequest name(Label name);

    /**
     * {@return cette demande} Ancrer la région sur un véhicule ({@code Ref.vessel}) la déclare comme lui appartenant :
     * c'est le lien officiel entre les deux.
     *
     * @param anchor la place dans l'espace
     */
    RegionRequest anchor(Anchor anchor);

    /**
     * {@return cette demande}
     *
     * @param seconds la durée de vie en secondes d'univers ; sans limite par défaut
     */
    RegionRequest lifetime(double seconds);

    /**
     * {@return cette demande}
     *
     * @param data les données du mod, copiées
     */
    RegionRequest data(CompoundTag data);

    /**
     * {@return la région créée ; en cas de refus rien n'est réservé}
     *
     * @throws IllegalStateException                           si la place n'a pas été donnée
     * @throws IllegalArgumentException                        si le type ou l'espace est inconnu
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si les boîtes chevauchent une région qui ne
     *                                                         l'accepte pas, si la limite par propriétaire est
     *                                                         atteinte ou si un mod annule
     */
    Region create();
}
