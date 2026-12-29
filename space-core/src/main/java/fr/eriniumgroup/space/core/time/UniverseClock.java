package fr.eriniumgroup.space.core.time;

/** Temps universel en secondes de jeu. Il n'avance que quand on le lui demande. */
public final class UniverseClock {
    /** Le maximum tant que la configuration n'en dit pas un autre. */
    public static final double MAX_RATE = 100_000;

    private final double maximum;
    private double time;
    private double rate;

    public UniverseClock(double time, double rate) {
        this(time, rate, MAX_RATE);
    }

    /** @param maximum la plus grande vitesse permise ; une vitesse demandée au-delà est refusée */
    public UniverseClock(double time, double rate, double maximum) {
        this.maximum = maximum;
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
        if (!(newRate >= 0 && newRate <= maximum)) {
            throw new IllegalArgumentException("rate must be between 0 and " + maximum + ": " + newRate);
        }
        rate = newRate;
    }

    /**
     * Pose l'heure, en avant ou en arrière.
     *
     * @throws IllegalArgumentException si elle n'est pas finie
     */
    public void setTime(double newTime) {
        if (!Double.isFinite(newTime)) {
            throw new IllegalArgumentException("time must be finite: " + newTime);
        }
        time = newTime;
    }

    public void advance(double realSeconds) {
        if (realSeconds > 0 && Double.isFinite(realSeconds)) {
            time += realSeconds * rate;
        }
    }

    public double maximumRate() {
        return maximum;
    }

    /** Avance l'heure d'autant de secondes d'univers ; une valeur négative ou indéfinie ne fait rien. */
    public void skip(double universeSeconds) {
        if (universeSeconds > 0 && Double.isFinite(universeSeconds)) {
            time += universeSeconds;
        }
    }

    /** Rattrape la durée d'arrêt du serveur. Une horloge système qui a reculé n'ajoute rien. */
    public void catchUp(long savedAtEpochMillis, long nowEpochMillis) {
        advance((nowEpochMillis - savedAtEpochMillis) / 1000.0);
    }
}
