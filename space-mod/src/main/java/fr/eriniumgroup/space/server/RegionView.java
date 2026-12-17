package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.regions.RegionImpl;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Une région vue par les mods : un instantané. */
record RegionView(RegionImpl record) implements Region {
    @Override
    public UUID id() {
        return record.id();
    }

    @Override
    public Id type() {
        return record.type();
    }

    @Override
    public Id dimension() {
        return record.dimension();
    }

    @Override
    public List<Box> boxes() {
        return record.boxes();
    }

    @Override
    public Optional<Owner> owner() {
        return record.ownerIfAny();
    }

    @Override
    public Label name() {
        return record.name();
    }

    @Override
    public Optional<Anchor> anchor() {
        return record.anchorIfAny();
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
    public double expiresAt() {
        return record.expiresAt();
    }
}
