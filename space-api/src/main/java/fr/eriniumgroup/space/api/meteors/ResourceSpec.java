package fr.eriniumgroup.space.api.meteors;

import java.util.List;
import java.util.Objects;

/**
 * Ce qu'une météorite laisse au fond de son cratère : des blocs, posés du centre vers le bord.
 *
 * <p>Pour des blocs à données (un coffre et son butin) ou des entités, une {@link MeteorCraterLaw} rend le plan entier.
 *
 * @param blocks les blocs, dans l'ordre de pose
 */
public record ResourceSpec(List<ResourceSpec.Entry> blocks) {
    /** Rien. */
    public static final ResourceSpec NONE = new ResourceSpec(List.of());
    /** Le plus de blocs qu'une météorite puisse porter. */
    public static final int MAX_BLOCKS = 65_536;

    /**
     * Vérifie et copie.
     *
     * @param blocks les blocs
     * @throws IllegalArgumentException s'il y en a plus de {@link #MAX_BLOCKS}
     */
    public ResourceSpec {
        blocks = List.copyOf(blocks);
        long total = blocks.stream().mapToLong(Entry::count).sum();
        if (total > MAX_BLOCKS) {
            throw new IllegalArgumentException("a meteor carries at most " + MAX_BLOCKS + " blocks, got " + total);
        }
    }

    /**
     * Un bloc et son nombre.
     *
     * @param state l'état du bloc, dans l'écriture des commandes ({@code minecraft:iron_ore},
     *              {@code mymod:ore[variant=1]})
     * @param count combien
     */
    public record Entry(String state, int count) {
        /**
         * Vérifie.
         *
         * @param state l'état
         * @param count le nombre, au moins 1
         */
        public Entry {
            Objects.requireNonNull(state, "state");
            if (count < 1) {
                throw new IllegalArgumentException("a resource needs at least one block, got " + count);
            }
        }
    }
}
