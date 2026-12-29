package fr.eriniumgroup.space.api.environment;

/**
 * L'intensité d'un danger d'un mod pour un sujet, déclarée par {@code RegisterSpaceEvent.hazard}. Le moteur la demande à
 * chaque relevé des sujets ({@code environment.sampleTicks}), comme ses propres dangers : les protections s'appliquent,
 * puis {@link EnvironmentExposureEvent}, puis les {@link EnvironmentRule}. Aucune dose n'est comptée : un mod qui en veut
 * une la garde.
 */
public interface HazardSource {

    /**
     * {@return l'intensité, dans l'unité du mod} Zéro, négatif ou {@code NaN} : pas exposé. Une source qui lève est
     * ignorée, et le journal le dit une fois.
     *
     * @param subject qui
     * @param here    les conditions où il est
     */
    double intensity(Subject subject, Environment here);
}
