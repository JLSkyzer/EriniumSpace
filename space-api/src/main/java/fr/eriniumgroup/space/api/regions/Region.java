package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** Une région à un moment donné. Instantané : après un changement, redemandez-la au service. */
public interface Region {

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return la dimension où elle est} */
    Id dimension();

    /** {@return ses boîtes} */
    List<Box> boxes();

    /** {@return son propriétaire, vide s'il n'y en a pas} */
    Optional<Owner> owner();

    /** {@return son nom} */
    Label name();

    /**
     * {@return sa place dans l'espace, vide pour une région qui n'en a pas (une base au sol)} Ancrée sur un véhicule, la
     * région est celle de ce véhicule ; elle reste, sans place, s'il est retiré.
     */
    Optional<Anchor> anchor();

    /** {@return une copie des données du mod} */
    CompoundTag data();

    /** {@return la version sous laquelle ces données sont écrites} */
    int dataVersion();

    /** {@return l'heure d'univers à laquelle elle disparaît, {@link Double#POSITIVE_INFINITY} si elle reste} */
    double expiresAt();

    /**
     * {@return {@code true} si le bloc est dans une de ses boîtes, sans regarder la dimension}
     *
     * @param pos le bloc
     */
    default boolean contains(BlockPos pos) {
        return boxes().stream().anyMatch(box -> box.contains(pos.getX(), pos.getY(), pos.getZ()));
    }

    /** {@return la référence de cette région} */
    default Ref ref() {
        return Ref.region(id());
    }
}
