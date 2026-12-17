package fr.eriniumgroup.space.core.time;

/** Temps universel en secondes de jeu. Il n'avance que quand on le lui demande. */
public final class UniverseClock {
    public static final double MAX_RATE = 100_000;

    private double time;
    private double rate;

    public UniverseClock(double time, double rate) {
        if (!Double.isFinite(time)) {
            throw new IllegalArgumentException("time must be finite");
        }
        this.time = time;
        setRate(rate);
    }

    public double time() {
        return time;
    }

    public double rate() {
        return rate;
    }

    public void setRate(double newRate) {
        if (!(newRate >= 0 && newRate <= MAX_RATE)) {
            throw new IllegalArgumentException("rate must be between 0 and " + MAX_RATE + ": " + newRate);
        }
        rate = newRate;
    }

    public void advance(double realSeconds) {
        if (realSeconds > 0 && Double.isFinite(realSeconds)) {
            time += realSeconds * rate;
        }
    }

    /** Rattrape la durée d'arrêt du serveur. Une horloge système qui a reculé n'ajoute rien. */
    public void catchUp(long savedAtEpochMillis, long nowEpochMillis) {
        advance((nowEpochMillis - savedAtEpochMillis) / 1000.0);
    }
}
