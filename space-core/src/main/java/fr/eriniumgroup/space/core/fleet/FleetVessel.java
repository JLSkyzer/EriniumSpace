package fr.eriniumgroup.space.core.fleet;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Un véhicule tel que le moteur le garde. Immuable : chaque changement en rend un autre, à ranger dans
 * {@link Fleet}.
 *
 * @param owner    {@code null} pour aucun
 * @param keptKeys les destinations dont la clé n'a pas pu être convertie, avec la version sous laquelle elle est écrite
 * @param embodiment le lien avec son corps qui dure, {@code null} s'il n'en a pas
 */
public record FleetVessel(UUID id, Id type, Owner owner, Label name, VesselState state, List<CrewMember> crew,
        Blob data, Map<Id, Blob> attachments, Map<Destination, Integer> keptKeys, Embodiment embodiment) {
    public FleetVessel {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(data, "data");
        crew = List.copyOf(crew);
        attachments = Map.copyOf(attachments);
        keptKeys = Map.copyOf(keptKeys);
    }

    public static FleetVessel create(UUID id, Id type, Owner owner, Label name, VesselState state, Blob data) {
        return new FleetVessel(id, type, owner, name, state, List.of(), data, Map.of(), Map.of(), null);
    }

    public Optional<Owner> ownerIfAny() {
        return Optional.ofNullable(owner);
    }

    public Optional<Embodiment> bodyLink() {
        return Optional.ofNullable(embodiment);
    }

    /** Vrai si la clé de cette destination n'est pas lisible par son type : elle ne mène nulle part. */
    public boolean unreadable(Destination destination) {
        return keptKeys.containsKey(destination);
    }

    public FleetVessel withType(Id value) {
        return new FleetVessel(id, value, owner, name, state, crew, data, attachments, keptKeys, embodiment);
    }

    public FleetVessel withState(VesselState value) {
        return new FleetVessel(id, type, owner, name, value, crew, data, attachments, keptKeys, embodiment);
    }

    public FleetVessel withOwner(Owner value) {
        return new FleetVessel(id, type, value, name, state, crew, data, attachments, keptKeys, embodiment);
    }

    public FleetVessel withName(Label value) {
        return new FleetVessel(id, type, owner, value, state, crew, data, attachments, keptKeys, embodiment);
    }

    public FleetVessel withCrew(List<CrewMember> value) {
        return new FleetVessel(id, type, owner, name, state, value, data, attachments, keptKeys, embodiment);
    }

    public FleetVessel withData(Blob value) {
        return new FleetVessel(id, type, owner, name, state, crew, value, attachments, keptKeys, embodiment);
    }

    public FleetVessel withAttachments(Map<Id, Blob> value) {
        return new FleetVessel(id, type, owner, name, state, crew, data, value, keptKeys, embodiment);
    }

    /** Le même avec ce lien de corps, {@code null} pour l'oublier. */
    public FleetVessel withBody(Embodiment value) {
        return new FleetVessel(id, type, owner, name, state, crew, data, attachments, keptKeys, value);
    }
}
