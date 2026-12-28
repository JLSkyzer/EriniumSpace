package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.world.entity.Entity;

/**
 * Ce qui protège : une combinaison, un blindage. Déclarée par {@code RegisterSpaceEvent.environmentProtection}. Les
 * facteurs de toutes les protections se multiplient : 1 laisse tout passer, 0 arrête tout, ce qui sort de [0 ; 1] y est
 * ramené, ce qui n'est pas un nombre (ou une exception) compte pour 1.
 *
 * <p>Elle n'agit pas sur le souffle : une combinaison qui fait respirer écoute {@code LivingBreatheEvent} de Forge, le
 * moteur y passant avant les auditeurs de priorité normale.
 */
public interface EnvironmentProtection {

    /** {@return son identifiant} */
    Id id();

    /**
     * {@return la part du danger qui atteint cette entité, de 0 à 1}
     *
     * @param entity le joueur
     * @param hazard le danger
     */
    double factor(Entity entity, Hazard hazard);

    /**
     * {@return la même pour un sujet} Par défaut, celle du joueur, et 1 pour un véhicule : un blindage de véhicule
     * redéfinit ceci.
     *
     * @param subject qui
     * @param hazard  le danger
     */
    default double factor(Subject subject, Hazard hazard) {
        return subject.player().map(player -> factor(player, hazard)).orElse(1.0);
    }
}
