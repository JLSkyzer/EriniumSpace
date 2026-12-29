package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.zones.ZoneRecord;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Une zone vue par les mods : un instantané. */
record ZoneSnapshot(ZoneRecord record, Anchor anchor, ZoneShape shape) implements Zone {
    @Override
    public UUID id() {
        return record.id();
    }

    @Override
    public Id type() {
        return record.type();
    }

    @Override
    public CompoundTag data() {
        return Convert.tag(record.data().bytes());
    }

    @Override
    public int dataVersion() {
        return record.data().version();
    }

    @Override
    public int priority() {
        return record.priority();
    }

    @Override
    public Optional<Owner> owner() {
        return record.ownerIfAny();
    }
}
