package fr.eriniumgroup.space.api.spaceevents;

/**
 * Une condition d'un événement : à son départ, pendant qu'il dure, avant de le suivre d'un autre. Appelée sur le fil du
 * serveur, sans effet de bord. Une condition qui lève est fausse (le moteur le journalise). Les conditions courantes sont
 * dans {@link EventConditions} ; un mod écrit les siennes en une ligne.
 */
@FunctionalInterface
public interface EventCondition {

    /**
     * {@return {@code true} si la condition tient}
     *
     * @param context le serveur, l'instant et la place de l'événement
     */
    boolean test(EventContext context);
}
