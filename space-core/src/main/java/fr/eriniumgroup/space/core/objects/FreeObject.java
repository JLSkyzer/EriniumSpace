package fr.eriniumgroup.space.core.objects;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Un objet libre tel qu'il est gardé. {@code expiresAt} vaut l'infini pour celui qui reste, {@code origin} est nul pour
 * celui qu'aucun remplisseur n'a créé.
 */
public record FreeObject(UUID id, Id type, Anchor anchor, Owner owner, Blob data, double expiresAt, Origin origin) {

    /** Le secteur dont il fait partie, où qu'il soit allé depuis, et le remplisseur qui l'y a mis. */
    public record Origin(SectorKey sector, Id filler) {
        public Origin {
            Objects.requireNonNull(sector, "sector");
            Objects.requireNonNull(filler, "filler");
        }
    }

    public FreeObject {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(data, "data");
        if (Double.isNaN(expiresAt)) {
            throw new IllegalArgumentException("an expiry time cannot be NaN");
        }
    }

    public FreeObject(UUID id, Id type, Anchor anchor, Owner owner, Blob data, double expiresAt) {
        this(id, type, anchor, owner, data, expiresAt, null);
    }

    public Optional<Owner> ownerIfAny() {
        return Optional.ofNullable(owner);
    }

    public Optional<Origin> originIfAny() {
        return Optional.ofNullable(origin);
    }

    public FreeObject withAnchor(Anchor value) {
        return new FreeObject(id, type, value, owner, data, expiresAt, origin);
    }

    public FreeObject withOwner(Owner value) {
        return new FreeObject(id, type, anchor, value, data, expiresAt, origin);
    }

    public FreeObject withData(Blob value) {
        return new FreeObject(id, type, anchor, owner, value, expiresAt, origin);
    }

    public FreeObject expiring(double when) {
        return new FreeObject(id, type, anchor, owner, data, when, origin);
    }

    /** {@return le même, qui ne fait plus partie d'aucun secteur} */
    public FreeObject withoutOrigin() {
        return new FreeObject(id, type, anchor, owner, data, expiresAt, null);
    }
}
