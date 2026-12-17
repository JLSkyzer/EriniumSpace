package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.fleet.Embodiment;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un véhicule tel que les mods le voient : un instantané. */
record VesselView(FleetVessel record, boolean bodyMissing) implements Vessel {

    @Override
    public UUID id() {
        return record.id();
    }

    @Override
    public Id type() {
        return record.type();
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
    public VesselState state() {
        return record.state();
    }

    @Override
    public List<CrewMember> crew() {
        return record.crew();
    }

    @Override
    public boolean wrecked() {
        return record.bodyLink().map(Embodiment::wrecked).orElse(false);
    }

    @Override
    public Optional<UUID> bodyKey() {
        return record.bodyLink().flatMap(Embodiment::keyIfAny);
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
    public Set<Id> attachmentKeys() {
        return record.attachments().keySet();
    }

    @Override
    public Optional<CompoundTag> attachment(Id key) {
        return Optional.ofNullable(record.attachments().get(key)).map(blob -> Convert.tag(blob.bytes()));
    }

    @Override
    public int attachmentVersion(Id key) {
        Blob blob = record.attachments().get(key);
        return blob == null ? 0 : blob.version();
    }
}
