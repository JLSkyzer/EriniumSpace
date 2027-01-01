package fr.eriniumgroup.space.core.fleet;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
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
 *                 que dire lequel reprendre. Celui à qui il n'en reste pas a un lien qui ne mène à rien ({@link #NOTHING_LEFT})
 * @param claimed  vrai si le véhicule est réparé et a encore à reprendre ce corps : il en recevra un neuf s'il n'est plus là
 */
public record Embodiment(Id provider, UUID key, WorldPos at, boolean wrecked, boolean claimed) {
    private static final Id NO_BODY = new Id("eriniumspace", "none");
    /** Le lien d'une épave dont le corps est détruit, ou n'était qu'une image : il ne fait que dire l'épave. */
    public static final Embodiment NOTHING_LEFT =
            new Embodiment(NO_BODY, null, new WorldPos(NO_BODY, Vec3d.ZERO, Quat.IDENTITY), true);

    public Embodiment {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(at, "at");
        if (wrecked && claimed) {
            throw new IllegalArgumentException("a wreck takes nothing back before it is repaired");
        }
    }

    public Embodiment(Id provider, UUID key, WorldPos at, boolean wrecked) {
        this(provider, key, at, wrecked, false);
    }

    public Optional<UUID> keyIfAny() {
        return Optional.ofNullable(key);
    }

    /** Vrai si c'est le lien d'une épave dont le corps, lui, n'est pas détruit. */
    public boolean leftBehind() {
        return wrecked && !provider.equals(NO_BODY);
    }

    /**
     * {@return ce par quoi le moteur reconnaît ce corps : sa clé, ou à défaut le véhicule}
     *
     * @param vessel le véhicule de ce lien
     */
    public UUID handle(UUID vessel) {
        return key == null ? vessel : key;
    }

    public Embodiment moved(WorldPos to) {
        return new Embodiment(provider, key, to, wrecked, claimed);
    }

    public Embodiment withWrecked(boolean wreck) {
        return new Embodiment(provider, key, at, wreck);
    }

    /** {@return le lien du même véhicule, réparé, tant qu'il n'a pas repris ce corps} */
    public Embodiment claim() {
        return new Embodiment(provider, key, at, false, true);
    }
}
