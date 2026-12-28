package fr.eriniumgroup.space.core.internal;

/** Une demande que les règles refusent ; le moteur la traduit pour les mods. */
public final class Refused extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public enum Reason {
        CANCELLED, NOT_ALLOWED, LIMIT_REACHED, OVERLAP, UNREACHABLE, BUSY, IN_USE, NEWER_DATA, WRECKED, CONDITION
    }

    private final Reason reason;

    public Refused(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
