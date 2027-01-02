package fr.eriniumgroup.space.core.integrity;

/**
 * Ce qu'on sait de la santé d'une pièce qu'un autre moteur tient, de 0 à 1 : la dernière qu'on a comptée, et celle qu'on lui a
 * demandé de poser et qu'il n'a peut-être pas encore posée. Ne change pas : chaque lecture en rend une autre.
 *
 * @param counted la dernière santé dont on a tiré ce que la pièce avait perdu ou repris
 * @param asked   la santé demandée et pas encore lue, {@code NaN} si l'on n'attend rien
 * @param from    la santé qu'on lisait en la demandant
 * @param since   le tick de cette demande
 */
public record PartWatch(double counted, double asked, double from, int since) {
    /** Deux santés aussi proches sont la même : l'autre moteur les compte en simple précision. L'écart n'est pas perdu. */
    public static final double SAME = 1e-5;
    /** Les ticks qu'une santé demandée met au moins à se lire. */
    public static final int LANDING = 2;
    /** Après ces ticks sans la lire, on la redemande. */
    public static final int AGAIN = 20;

    /**
     * Une lecture.
     *
     * @param after  ce qu'on sait maintenant
     * @param change ce que la pièce a repris depuis le dernier compte, négatif si elle a perdu
     */
    public record Reading(PartWatch after, double change) {
    }

    /** {@return une pièce dont on compte cette santé, sans rien lui demander} */
    public static PartWatch of(double health) {
        return new PartWatch(health, Double.NaN, Double.NaN, 0);
    }

    /** {@return vrai si la santé demandée n'a pas encore été lue : jusque-là, c'est elle qui vaut} */
    public boolean waiting() {
        return !Double.isNaN(asked);
    }

    /** {@return la santé que la pièce a, ou aura} */
    public double expected() {
        return waiting() ? asked : counted;
    }

    /**
     * {@return vrai s'il faut la relire sans attendre son tour} Une santé demandée se confirme dès qu'elle est posée : sinon une
     * pièce réparée puis abîmée comme avant passerait pour une pièce pas encore réparée, et le serait une seconde fois.
     */
    public boolean listening(int tick) {
        return waiting() && tick - since >= LANDING;
    }

    /** {@return vrai s'il est temps de redemander} */
    public boolean overdue(int tick) {
        return waiting() && tick - since >= AGAIN;
    }

    /**
     * {@return la même pièce, dont on vient de demander la santé}
     *
     * @param health la santé demandée
     * @param now    celle qu'on lit encore
     */
    public PartWatch ask(double health, double now, int tick) {
        return new PartWatch(counted, health, now, tick);
    }

    /**
     * Compte ce que la pièce a perdu ou repris. Tant que la santé demandée n'a pas été posée, rien ne compte : une pièce
     * tout juste revenue se lit intacte un instant, et une pièce réparée se lit encore abîmée.
     */
    public Reading read(double health, int tick) {
        if (!waiting()) {
            return Math.abs(health - counted) <= SAME ? new Reading(this, 0) : new Reading(of(health), health - counted);
        }
        boolean moved = Math.abs(health - from) > SAME || Math.abs(asked - from) <= SAME;
        if (tick - since < LANDING || health > asked + SAME || !moved) {
            return new Reading(this, 0);
        }
        // Posée, et peut-être déjà frappée depuis.
        return Math.abs(health - asked) <= SAME ? new Reading(of(asked), 0) : new Reading(of(health), health - asked);
    }
}
