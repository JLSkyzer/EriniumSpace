package fr.eriniumgroup.space.core.generation;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import java.util.Objects;
import java.util.SplittableRandom;

/** Le contexte que {@link GenerationContext#of} construit. */
final class CellContext implements GenerationContext {
    private final String namespace;
    private final String root;
    private final GalaxyGrid grid;
    private final GalaxyCell cell;
    private final long seed;
    private final SplittableRandom random;

    CellContext(String namespace, String root, long universeSeed, GalaxyGrid grid, GalaxyCell cell) {
        this.namespace = Objects.requireNonNull(namespace, "namespace");
        this.root = Objects.requireNonNull(root, "root");
        if (root.isEmpty()) {
            throw new IllegalArgumentException("an identifier root cannot be empty");
        }
        this.grid = Objects.requireNonNull(grid, "grid");
        this.cell = Objects.requireNonNull(cell, "cell");
        this.seed = CellSeed.of(universeSeed, cell);
        this.random = new SplittableRandom(seed);
        // Refuse tout de suite un espace de noms qui ne ferait jamais d'identifiant.
        id("check");
    }

    @Override
    public GalaxyCell cell() {
        return cell;
    }

    @Override
    public long seed() {
        return seed;
    }

    @Override
    public double cellLightYears() {
        return grid.cellLightYears();
    }

    @Override
    public GalacticPos origin() {
        return grid.origin(cell);
    }

    @Override
    public SplittableRandom random() {
        return random;
    }

    @Override
    public Id id(String local) {
        return new Id(namespace, root + "/" + cell.key() + "/" + Objects.requireNonNull(local, "local"));
    }
}
