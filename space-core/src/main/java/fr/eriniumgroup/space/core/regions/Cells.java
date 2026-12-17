package fr.eriniumgroup.space.core.regions;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/** Les parcelles contiguës d'un espace prises par une région : {@code width} en x, {@code depth} en z. */
public record Cells(Id space, int x, int z, int width, int depth) {
    public Cells {
        Objects.requireNonNull(space, "space");
        if (width < 1 || depth < 1) {
            throw new IllegalArgumentException("a region takes at least one cell each way");
        }
    }
}
