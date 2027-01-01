package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import java.util.Optional;

/**
 * A thing that has just been hit, and may be destroyed by it.
 *
 * @param request   the hit
 * @param integrity the points of the thing now that it is done
 * @param usual     what the engine does if no rule answers: empty as long as a vital component has points left, if none is
 *                  vital, or if the thing is a wreck already
 */
public record DestructionContext(DamageRequest request, Integrity integrity, Optional<Destruction> usual) {

    /**
     * Checks that nothing is missing.
     *
     * @param request   the hit
     * @param integrity the points of the thing now
     * @param usual     what the engine does if no rule answers
     */
    public DestructionContext {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(integrity, "integrity");
        Objects.requireNonNull(usual, "usual");
    }

    /** {@return what was hit} */
    public Ref target() {
        return request.target();
    }
}
