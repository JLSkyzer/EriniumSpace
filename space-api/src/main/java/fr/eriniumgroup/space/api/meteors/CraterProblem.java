package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import java.util.Objects;

/**
 * Pourquoi le cratère d'une météorite attend, ou n'a pas pu être posé.
 *
 * @param reason    le motif, pour un mod : un de ceux de {@code SpaceRefusedException} ({@code BUSY}, une construction
 *                  tient la place ; {@code UNREACHABLE}, la place n'est pas là ; {@code CANCELLED} ; …) ou
 *                  {@link #FAILED}
 * @param message   ce qui se dit à un opérateur, traduisible
 * @param abandoned vrai si le cratère est abandonné ; faux tant que le moteur le retente
 *                  ({@code meteors.craterRetrySeconds})
 */
public record CraterProblem(Id reason, Notice message, boolean abandoned) {
    /** Le motif d'une erreur : la loi de cratère ou la pose a levé. Le journal du serveur dit laquelle. */
    public static final Id FAILED = new Id("eriniumspace", "failed");

    /**
     * Refuse les valeurs nulles.
     *
     * @param reason    le motif
     * @param message   ce qui se dit
     * @param abandoned vrai si le cratère est abandonné
     */
    public CraterProblem {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(message, "message");
    }
}
