package fr.eriniumgroup.space.core.objects;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Un objet libre tel qu'il est gardé. {@code expiresAt} vaut l'infini pour celui qui reste. */
public record FreeObject(UUID id, Id type, Anchor anchor, Owner owner, Blob data, double expiresAt) {
    public FreeObject {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(data, "data");
        if (Double.isNaN(expiresAt)) {
            throw new IllegalArgumentException("an expiry time cannot be NaN");
        }
    }

    public Optional<Owner> ownerIfAny() {
        return Optional.ofNullable(owner);
    }

    public FreeObject withAnchor(Anchor value) {
        return new FreeObject(id, type, value, owner, data, expiresAt);
    }

    public FreeObject withOwner(Owner value) {
        return new FreeObject(id, type, anchor, value, data, expiresAt);
    }

    public FreeObject withData(Blob value) {
        return new FreeObject(id, type, anchor, owner, value, expiresAt);
    }

    public FreeObject expiring(double when) {
        return new FreeObject(id, type, anchor, owner, data, when);
    }
}
