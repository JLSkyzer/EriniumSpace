package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.api.environment.EnvironmentProtection;
import fr.eriniumgroup.space.api.environment.Hazard;
import fr.eriniumgroup.space.api.environment.Subject;
import fr.eriniumgroup.space.core.Id;
import java.util.List;
import java.util.function.BiConsumer;

/** La part d'un danger que les protections des mods laissent passer. */
public final class Protections {
    private Protections() {
    }

    /**
     * {@return le produit des facteurs, chacun ramené à [0 ; 1]} Un facteur qui n'est pas un nombre, ou une protection
     * qui lève, compte pour 1.
     */
    public static double factor(List<EnvironmentProtection> protections, Subject subject, Hazard hazard,
            BiConsumer<Id, Throwable> onError) {
        double through = 1;
        for (EnvironmentProtection protection : protections) {
            try {
                double factor = protection.factor(subject, hazard);
                if (!Double.isNaN(factor)) {
                    through *= Math.max(0, Math.min(1, factor));
                }
            } catch (RuntimeException | LinkageError error) {
                onError.accept(protection.id(), error);
            }
        }
        return through;
    }
}
