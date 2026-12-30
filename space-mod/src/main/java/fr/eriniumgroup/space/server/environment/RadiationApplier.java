package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.doses.DoseLedger;
import fr.eriniumgroup.space.core.storage.Records;
import java.util.List;
import java.util.UUID;

/** Les doses de rayonnement : comptées, plafonnées, décroissantes, sauvegardées. */
public final class RadiationApplier {
    private final DoseLedger ledger;

    public RadiationApplier(Records store) {
        this.ledger = new DoseLedger(store);
    }

    public double dose(UUID subject) {
        return ledger.dose(subject);
    }

    /** {@return ce que ce flux ajoute à la dose pendant ce temps, sans dépasser le plafond} */
    public double increment(UUID subject, double sievertsPerHour, double seconds, double maximum) {
        double received = sievertsPerHour * seconds / 3600;
        double room = maximum - ledger.dose(subject);
        double added = Math.min(received, room);
        return added > 0 && Double.isFinite(added) ? added : 0;
    }

    public void add(UUID subject, double sieverts) {
        ledger.add(subject, sieverts);
    }

    public boolean set(UUID subject, double sieverts, double maximum) {
        if (!(sieverts >= 0) || !Double.isFinite(sieverts)) {
            throw new IllegalArgumentException("not a dose: " + sieverts);
        }
        return ledger.set(subject, Math.min(sieverts, maximum));
    }

    public void decay(double perHour, long seconds) {
        ledger.decay(perHour, seconds);
    }

    public List<Notice> problems() {
        return ledger.problems();
    }
}
