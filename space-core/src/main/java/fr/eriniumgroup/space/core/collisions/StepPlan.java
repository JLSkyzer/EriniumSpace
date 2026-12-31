package fr.eriniumgroup.space.core.collisions;

/**
 * En combien de morceaux regarder un pas de temps : une chose va en ligne droite pendant chacun, donc un long pas se
 * coupe.
 *
 * @param pieces le nombre de morceaux, un au moins
 * @param coarse vrai si ces morceaux sont plus longs que demandé : il en aurait fallu plus que permis
 */
public record StepPlan(int pieces, boolean coarse) {

    /**
     * @param seconds    la durée du pas, en secondes d'univers
     * @param longest    la durée d'un morceau au plus ; zéro : un pas n'est jamais coupé
     * @param mostPieces le nombre de morceaux au plus ; zéro : pas de limite
     */
    public static StepPlan of(double seconds, double longest, int mostPieces) {
        if (longest <= 0 || seconds <= longest) {
            return new StepPlan(1, false);
        }
        double wanted = Math.ceil(seconds / longest);
        int most = mostPieces <= 0 ? Integer.MAX_VALUE : mostPieces;
        return wanted <= most ? new StepPlan((int) wanted, false) : new StepPlan(most, true);
    }

    /** {@return la fin de ce morceau, compté depuis zéro} Celle du dernier est exactement celle du pas. */
    public double end(double from, double to, int piece) {
        return piece >= pieces - 1 ? to : from + (to - from) * ((piece + 1.0) / pieces);
    }
}
