package fr.eriniumgroup.space.api.meteors;

/**
 * La loi d'un vol, déclarée par {@code RegisterSpaceEvent.meteorTrajectory} et choisie par
 * {@link MeteorSpec#trajectory}. Appelée à chaque tick sur le fil du serveur, pour chaque météorite qui la choisit.
 *
 * <p>La loi dit où la météorite va et ce qu'il en reste ; le moteur juge ce qu'elle rencontre en chemin (sol, engins,
 * chunks non chargés) et la tient pour consumée sous {@code meteors.burnedBelowKg}. Une loi qui lève abandonne la
 * météorite ; dit une fois au journal.
 */
@FunctionalInterface
public interface MeteorTrajectory {

    /**
     * {@return le pas suivant}
     *
     * @param moment la météorite et ce qui l'entoure
     */
    MeteorStep step(MeteorMoment moment);
}
