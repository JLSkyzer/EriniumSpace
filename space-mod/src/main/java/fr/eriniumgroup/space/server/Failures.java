package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import java.util.List;
import java.util.concurrent.CompletionException;

/** Ce qu'une panne dit à un joueur ou à un opérateur, traduisible autant qu'elle le permet. */
public final class Failures {
    private Failures() {
    }

    /** Une panne du moteur dont le message a une traduction ; son texte est l'anglais de secours. */
    public static final class Known extends IllegalStateException {
        private final transient Notice notice;

        public Known(Notice notice) {
            super(notice.text());
            this.notice = notice;
        }

        public Known(Notice notice, Throwable cause) {
            super(notice.text(), cause);
            this.notice = notice;
        }

        public Notice notice() {
            return notice;
        }
    }

    /**
     * {@return ce que cette panne dit} La raison d'un refus du moteur est traduite, son détail technique reste tel quel ;
     * le message d'une autre exception est repris tel quel.
     */
    public static Notice notice(Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof Known known && known.notice() != null) {
            return known.notice();
        }
        String detail = cause.getMessage() == null ? cause.toString() : cause.getMessage();
        if (cause instanceof SpaceRefusedException refusal) {
            Id reason = refusal.reason();
            String name = reason.namespace().equals("eriniumspace") ? reason.path()
                    : reason.namespace() + "." + reason.path();
            return new Notice("eriniumspace.command.refused", "Refused (%1$s): %2$s", List.of(
                    new Notice("eriniumspace.command.reason." + name, reason.path().replace('_', ' '), List.of()),
                    Notice.literal(detail)));
        }
        return Notice.literal(detail);
    }
}
