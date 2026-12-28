package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;

/**
 * Ce qu'une exposition fait à un sujet : dégâts, effets, pannes. Le moteur n'en a aucune. Déclarée par
 * {@code RegisterSpaceEvent.environmentRule}, appelée sur le fil du serveur à chaque relevé d'une exposition que
 * personne n'a annulée ({@link EnvironmentExposureEvent}). Ce qu'elle lève est journalisé une fois.
 */
public interface EnvironmentRule {

    /** {@return son identifiant} */
    Id id();

    /**
     * Un sujet est exposé.
     *
     * @param subject     qui
     * @param environment les conditions où il est
     * @param exposure    à quoi, et combien
     */
    void apply(Subject subject, Environment environment, Exposure exposure);
}
