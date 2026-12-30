package fr.eriniumgroup.space.server;

/**
 * La palette de blocs d'une section suivie par {@link BlockGuard}. Ajouté aux conteneurs à palette par un mixin : un seul
 * champ, car un monde en tient des millions.
 */
public interface GuardedPalette {
    void eriniumspace$follow(GuardedSection section);
}
