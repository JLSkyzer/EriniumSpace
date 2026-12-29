package fr.eriniumgroup.space.example.common;

import fr.eriniumgroup.space.api.environment.Hazard;

/** Quels dangers l'exemple annonce à un joueur. Sans Minecraft, pour s'essayer sans jeu. */
public final class Warnings {
    private Warnings() {
    }

    /**
     * @param value          l'intensité du danger (en sieverts par heure pour le rayonnement)
     * @param radiationFloor sous ce rayonnement, on ne dit rien
     * @return vrai si ce danger vaut un message
     */
    public static boolean worthTelling(Hazard hazard, double value, double radiationFloor) {
        return value > 0 && (!hazard.equals(Hazard.RADIATION) || value >= radiationFloor);
    }
}
