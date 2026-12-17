package fr.eriniumgroup.space.api.zones;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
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
}
