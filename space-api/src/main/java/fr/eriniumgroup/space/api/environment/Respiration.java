package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.Set;

/**
 * Ce qu'il faut à une créature pour respirer. Elle suffoque quand elle a besoin d'air et que la pression des gaz qu'elle
 * respire reste sous {@code minimumKpa}. Sans gaz nommé, ou là où la composition n'est pas dite, toute la pression
 * compte.
 *
 * <p>Sans règle : les morts-vivants (sauf l'étiquette {@link EnvironmentTags#NEEDS_AIR}) et l'étiquette
 * {@link EnvironmentTags#DOES_NOT_BREATHE} n'ont pas besoin d'air ; les gaz sont ceux des réglages et des
 * {@code breathableGas} ; le minimum est {@code environment.breath.minOxygenKpa}.
 *
 * @param needsAir   vrai si elle peut suffoquer
 * @param gases      les gaz qu'elle respire
 * @param minimumKpa la pression partielle qu'il lui faut, en kPa
 */
public record Respiration(boolean needsAir, Set<Id> gases, double minimumKpa) {

    /**
     * Copie les gaz.
     *
     * @param needsAir   vrai si elle peut suffoquer
     * @param gases      les gaz qu'elle respire
     * @param minimumKpa la pression partielle qu'il lui faut, en kPa
     */
    public Respiration {
        gases = Set.copyOf(Objects.requireNonNull(gases, "gases"));
    }

    /**
     * {@return la même avec ce besoin d'air}
     *
     * @param needs vrai si elle peut suffoquer
     */
    public Respiration withNeedsAir(boolean needs) {
        return new Respiration(needs, gases, minimumKpa);
    }

    /**
     * {@return la même avec ces gaz}
     *
     * @param breathed les gaz qu'elle respire
     */
    public Respiration withGases(Set<Id> breathed) {
        return new Respiration(needsAir, breathed, minimumKpa);
    }

    /**
     * {@return la même avec ce minimum}
     *
     * @param kpa la pression partielle qu'il lui faut, en kPa
     */
    public Respiration withMinimumKpa(double kpa) {
        return new Respiration(needsAir, gases, kpa);
    }
}
