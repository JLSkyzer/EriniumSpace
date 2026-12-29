package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/**
 * Ce qui menace un sujet. Le moteur n'en blesse personne : il calcule l'exposition, la publie
 * ({@link EnvironmentExposureEvent}) et la donne aux {@link EnvironmentRule}. Le souffle, lui, passe par
 * {@code LivingBreatheEvent} de Forge. Le moteur en relève quatre ; un mod ajoute les siens par
 * {@code RegisterSpaceEvent.hazard} : des spores, une pression écrasante, une pluie acide.
 *
 * @param id son identifiant
 */
public record Hazard(Id id) {
    /** Le rayonnement, en Sv/h. */
    public static final Hazard RADIATION = new Hazard(new Id("eriniumspace", "radiation"));
    /** Le froid : kelvins sous {@code environment.thermal.coldBelowKelvin}. */
    public static final Hazard COLD = new Hazard(new Id("eriniumspace", "cold"));
    /** La chaleur : kelvins au-dessus de {@code environment.thermal.heatAboveKelvin}. */
    public static final Hazard HEAT = new Hazard(new Id("eriniumspace", "heat"));
    /** Le vide : kilopascals sous {@code environment.vacuum.belowKpa}. */
    public static final Hazard VACUUM = new Hazard(new Id("eriniumspace", "vacuum"));

    /**
     * Vérifie l'identifiant.
     *
     * @param id son identifiant
     */
    public Hazard {
        Objects.requireNonNull(id, "id");
    }
}
