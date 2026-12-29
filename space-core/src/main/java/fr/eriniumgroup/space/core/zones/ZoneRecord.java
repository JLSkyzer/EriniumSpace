package fr.eriniumgroup.space.core.zones;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Une zone telle qu'elle est sauvegardée. La forme est gardée par sa sorte et ses paramètres, sans les lire : la
 * fabrique du mod qui la déclare les relit.
 *
 * @param owner    à qui elle est, ou {@code null}
 * @param priority quand des zones se recouvrent, la plus haute a le dernier mot
 */
public record ZoneRecord(UUID id, Id type, Anchor anchor, Id shape, String shapeParams, int shapeVersion, Blob data,
        Owner owner, int priority) {

    /** Une zone de priorité 0. */
    public ZoneRecord(UUID id, Id type, Anchor anchor, Id shape, String shapeParams, int shapeVersion, Blob data,
            Owner owner) {
        this(id, type, anchor, shape, shapeParams, shapeVersion, data, owner, 0);
    }

    public ZoneRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(shapeParams, "shapeParams");
        Objects.requireNonNull(data, "data");
        if (shapeVersion < 0) {
            throw new IllegalArgumentException("invalid shape version " + shapeVersion);
        }
    }

    public Optional<Owner> ownerIfAny() {
        return Optional.ofNullable(owner);
    }

    public ZoneRecord withAnchor(Anchor moved) {
        return new ZoneRecord(id, type, moved, shape, shapeParams, shapeVersion, data, owner, priority);
    }

    public ZoneRecord withShape(Id kind, String params, int version) {
        return new ZoneRecord(id, type, anchor, kind, params, version, data, owner, priority);
    }

    public ZoneRecord withData(Blob replacement) {
        return new ZoneRecord(id, type, anchor, shape, shapeParams, shapeVersion, replacement, owner, priority);
    }

    public ZoneRecord withPriority(int replacement) {
        return new ZoneRecord(id, type, anchor, shape, shapeParams, shapeVersion, data, owner, replacement);
    }
}
