package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.objects.FreeObject;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un objet libre vu par les mods : un instantané. */
record ObjectView(FreeObject record) implements SpaceObject {
    @Override
    public UUID id() {
        return record.id();
    }

    @Override
    public Id type() {
        return record.type();
    }

    @Override
    public Anchor anchor() {
        return record.anchor();
    }

    @Override
    public Optional<Owner> owner() {
        return record.ownerIfAny();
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
