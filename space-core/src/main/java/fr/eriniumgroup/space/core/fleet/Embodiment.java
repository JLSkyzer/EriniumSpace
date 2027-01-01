package fr.eriniumgroup.space.core.fleet;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Le lien d'un véhicule avec un corps qui dure : un corps qui porte un état (énergie, dégâts) et qu'on retrouve au lieu
 * d'en refaire un. Tant qu'il est noté, le véhicule n'en reçoit pas d'autre.
 *
 * @param provider le fournisseur de corps qui l'a fait
 * @param key      ce par quoi ce fournisseur le retrouve, {@code null} s'il n'en donne pas
 * @param at       sa dernière place connue
 * @param wrecked  vrai si le véhicule est une épave, jusqu'à sa réparation. Son corps est alors à lui-même : ce lien ne fait
 *                 que dire lequel reprendre. Celui à qui il n'en reste pas a un lien qui ne mène à rien
 */
public record Embodiment(Id provider, UUID key, WorldPos at, boolean wrecked) {
    public Embodiment {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(at, "at");
    }

    public Optional<UUID> keyIfAny() {
        return Optional.ofNullable(key);
    }

    public Embodiment moved(WorldPos to) {
        return new Embodiment(provider, key, to, wrecked);
    }

    public Embodiment withWrecked(boolean wreck) {
        return new Embodiment(provider, key, at, wreck);
    }
}
