package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un événement spatial vu par les mods : un instantané. */
record SpaceEventView(SpaceEventImpl record) implements SpaceEvent {
    @Override
    public UUID id() {
        return record.id();
    }

    @Override
    public Id type() {
        return record.type();
    }

    @Override
    public State state() {
        return State.valueOf(record.state().name());
    }

    @Override
    public double start() {
        return record.start();
    }

    @Override
    public double end() {
        return record.end();
    }

    @Override
    public Optional<Anchor> anchor() {
        return Optional.ofNullable(record.anchor());
    }

    @Override
    public CompoundTag data() {
        return Convert.tag(record.data().bytes());
    }

    @Override
    public int dataVersion() {
        return record.data().version();
    }
}
