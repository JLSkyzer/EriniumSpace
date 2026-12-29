package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.world.entity.LivingEntity;

/**
 * Qui respire, quoi et à partir de quelle pression : un extraterrestre, un mort-vivant qui a besoin d'air, un robot qui
 * n'en a pas besoin. Déclarée par {@code RegisterSpaceEvent.breathRule}. Les règles s'enchaînent dans l'ordre de leur
 * déclaration : chacune reçoit ce que la précédente a dit.
 *
 * <p>Elle n'est demandée que là où le souffle s'applique ({@code environment.apply.breathing}) et où la pression est
 * dite ; les joueurs invulnérables, les joueurs factices et ce qui n'a pas la tête dans l'air ne sont jamais jugés.
 */
public interface BreathRule {

    /** {@return son identifiant} */
    Id id();

    /**
     * {@return ce qu'il faut à cette créature, ici} Une règle qui n'a rien à dire rend {@code usual}. Si elle lève,
     * elle est ignorée et le journal le dit une fois.
     *
     * @param entity      la créature
     * @param environment les conditions à ses yeux
     * @param usual       ce qu'il lui faut avant cette règle
     */
    Respiration breath(LivingEntity entity, Environment environment, Respiration usual);
}
