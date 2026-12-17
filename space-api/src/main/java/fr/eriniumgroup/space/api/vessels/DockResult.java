package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/**
 * Ce qu'a donné une demande d'amarrage. Ce n'est pas une énumération : le moteur et les mods peuvent ajouter des
 * raisons sans casser ceux qui les lisent. Comparer avec {@code equals}.
 */
public final class DockResult {
    /** Les deux corps sont amarrés. */
    public static final DockResult DOCKED = engine("docked");
    /** L'une des prises n'existe pas. */
    public static final DockResult UNKNOWN_SOCKET = engine("unknown_socket");
    /** Les deux prises ne vont pas ensemble. */
    public static final DockResult INCOMPATIBLE = engine("incompatible");
    /** L'une des prises tient déjà quelque chose. */
    public static final DockResult SOCKET_BUSY = engine("socket_busy");
    /** Trop loin, ou dans un autre monde. */
    public static final DockResult UNREACHABLE = engine("unreachable");
    /** Un mod ou le moteur physique refuse. */
    public static final DockResult REFUSED = engine("refused");
    /** L'un des véhicules n'a pas de corps en ce moment. */
    public static final DockResult NO_BODY = engine("no_body");

    private final Id reason;

    private DockResult(Id reason) {
        this.reason = reason;
    }

    private static DockResult engine(String path) {
        return new DockResult(new Id("eriniumspace", path));
    }

    /**
     * {@return le résultat de cette raison}
     *
     * @param reason une raison du mod
     */
    public static DockResult of(Id reason) {
        return new DockResult(Objects.requireNonNull(reason, "reason"));
    }

    /** {@return la raison} */
    public Id reason() {
        return reason;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof DockResult result && result.reason.equals(reason);
    }

    @Override
    public int hashCode() {
        return reason.hashCode();
    }

    @Override
    public String toString() {
        return reason.toString();
    }
}
