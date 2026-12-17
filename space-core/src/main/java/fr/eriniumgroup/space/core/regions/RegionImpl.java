package fr.eriniumgroup.space.core.regions;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Une région telle qu'elle est gardée. {@code cells} n'existe que pour celle qui a pris des parcelles d'un espace ;
 * {@code expiresAt} vaut l'infini pour celle qui reste.
 */
public record RegionImpl(UUID id, Id type, Id dimension, List<Box> boxes, Owner owner, Label name, Anchor anchor,
        Blob data, double expiresAt, Cells cells) {
    public RegionImpl {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(data, "data");
        boxes = List.copyOf(boxes);
        if (boxes.isEmpty()) {
            throw new IllegalArgumentException("a region needs at least one box");
        }
        if (Double.isNaN(expiresAt)) {
            throw new IllegalArgumentException("an expiry time cannot be NaN");
        }
    }

    public Optional<Owner> ownerIfAny() {
        return Optional.ofNullable(owner);
    }

    public Optional<Anchor> anchorIfAny() {
        return Optional.ofNullable(anchor);
    }

    public boolean contains(int x, int y, int z) {
        for (Box box : boxes) {
            if (box.contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    public boolean intersects(Id otherDimension, List<Box> others) {
        return dimension.equals(otherDimension)
                && boxes.stream().anyMatch(box -> others.stream().anyMatch(box::intersects));
    }

    /** La somme des volumes de ses boîtes : la plus petite est la plus intérieure. */
    public double volume() {
        double volume = 0;
        for (Box box : boxes) {
            volume += (box.maxX() - (double) box.minX() + 1) * (box.maxY() - (double) box.minY() + 1)
                    * (box.maxZ() - (double) box.minZ() + 1);
        }
        return volume;
    }

    public RegionImpl withBoxes(List<Box> value) {
        return new RegionImpl(id, type, dimension, value, owner, name, anchor, data, expiresAt, cells);
    }

    public RegionImpl withOwner(Owner value) {
        return new RegionImpl(id, type, dimension, boxes, value, name, anchor, data, expiresAt, cells);
    }

    public RegionImpl withName(Label value) {
        return new RegionImpl(id, type, dimension, boxes, owner, value, anchor, data, expiresAt, cells);
    }

    public RegionImpl withAnchor(Anchor value) {
        return new RegionImpl(id, type, dimension, boxes, owner, name, value, data, expiresAt, cells);
    }

    public RegionImpl withData(Blob value) {
        return new RegionImpl(id, type, dimension, boxes, owner, name, anchor, value, expiresAt, cells);
    }

    public RegionImpl expiring(double when) {
        return new RegionImpl(id, type, dimension, boxes, owner, name, anchor, data, when, cells);
    }
}
