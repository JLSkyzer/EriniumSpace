package fr.eriniumgroup.space.api.environment;

/**
 * Ce qui menace un sujet. Le moteur n'en blesse personne : il calcule l'exposition, la publie
 * ({@link EnvironmentExposureEvent}) et la donne aux {@link EnvironmentRule}. Le souffle, lui, passe par
 * {@code LivingBreatheEvent} de Forge.
 */
public enum Hazard {
    /** Le rayonnement, en Sv/h. */
    RADIATION,
    /** Le froid : kelvins sous {@code environment.thermal.coldBelowKelvin}. */
    COLD,
    /** La chaleur : kelvins au-dessus de {@code environment.thermal.heatAboveKelvin}. */
    HEAT,
    /** Le vide : kilopascals sous {@code environment.vacuum.belowKpa}. */
    VACUUM
}
