package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Une zone à un moment donné. Instantané. */
public interface Zone {

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return sa place} */
    Anchor anchor();

    /** {@return sa forme} */
    ZoneShape shape();

    /** {@return une copie de ses données} */
    CompoundTag data();

    /** {@return la version sous laquelle ces données sont écrites} */
    int dataVersion();

    /**
     * {@return sa priorité} Quand des zones se recouvrent, la plus haute a le dernier mot ; à priorité égale, la plus
     * petite. 0 sauf réglage contraire.
     */
    default int priority() {
        return 0;
    }

    /** {@return son propriétaire, s'il en a un} */
    default Optional<Owner> owner() {
        return Optional.empty();
    }
}
