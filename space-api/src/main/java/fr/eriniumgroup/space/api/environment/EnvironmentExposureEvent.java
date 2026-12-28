package fr.eriniumgroup.space.api.environment;

import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Un sujet est exposé. Publié sur le bus de Forge, sur le serveur, à chaque relevé d'une exposition, avant que la dose
 * soit comptée et les {@link EnvironmentRule} appelées : l'annuler empêche les deux. Un auditeur qui lève n'annule pas.
 */
@Cancelable
public class EnvironmentExposureEvent extends Event {
    private final Subject subject;
    private final Environment environment;
    private final Exposure exposure;

    /**
     * Réservé au moteur.
     *
     * @param subject     qui
     * @param environment les conditions où il est
     * @param exposure    à quoi, et combien
     */
    public EnvironmentExposureEvent(Subject subject, Environment environment, Exposure exposure) {
        this.subject = Objects.requireNonNull(subject, "subject");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.exposure = Objects.requireNonNull(exposure, "exposure");
    }

    /** {@return qui est exposé} */
    public Subject subject() {
        return subject;
    }

    /** {@return les conditions où il est} */
    public Environment environment() {
        return environment;
    }

    /** {@return l'exposition} */
    public Exposure exposure() {
        return exposure;
    }

    /** {@return ce qui menace} */
    public Hazard hazard() {
        return exposure.hazard();
    }

    /** {@return son intensité, protections déduites} */
    public double value() {
        return exposure.value();
    }

    /** {@return les sieverts accumulés avec ce relevé} */
    public double dose() {
        return exposure.dose();
    }
}
