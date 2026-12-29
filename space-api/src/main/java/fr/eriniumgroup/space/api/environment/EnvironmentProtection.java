package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.world.entity.Entity;

/**
 * Ce qui protège ou expose : une combinaison, un blindage, une fragilité. Déclarée par
 * {@code RegisterSpaceEvent.environmentProtection}. Les facteurs de toutes les protections se multiplient : 1 laisse
 * tout passer, 0 arrête tout, au-delà de 1 le danger est plus fort ; un négatif compte pour 0, ce qui n'est pas un
 * nombre fini (ou une exception) pour 1.
 *
 * <p>Elle n'agit pas sur le souffle : qui respire et quoi se dit par une {@link BreathRule} ; une combinaison qui fait
 * respirer peut aussi écouter {@code LivingBreatheEvent} de Forge, le moteur y passant avant les auditeurs de priorité
 * normale.
 */
public interface EnvironmentProtection {

    /** {@return son identifiant} */
    Id id();

    /**
     * {@return le facteur du danger qui atteint cette entité : 1 en entier, 0 pas du tout}
     *
     * @param entity le joueur, ou une créature exposée
     * @param hazard le danger
     */
    double factor(Entity entity, Hazard hazard);

    /**
     * {@return la même pour un sujet} Par défaut, celle de sa créature (joueur ou créature exposée), et 1 pour un
     * véhicule : un blindage de véhicule redéfinit ceci.
     *
     * @param subject qui
     * @param hazard  le danger
     */
    default double factor(Subject subject, Hazard hazard) {
        return subject.entity().map(found -> factor(found, hazard)).orElse(1.0);
    }
}
