package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.Id;
import java.util.List;
import java.util.Objects;

/**
 * Une suite d'événements : chaque étape part, son délai écoulé depuis la fin de la précédente (depuis le démarrage du
 * scénario pour la première), dès que sa condition et celles de son type tiennent. La progression est sauvegardée.
 *
 * <p>Un départ refusé (condition du type fausse, {@code events.maxActive} atteint, ou annulé par un mod) n'est retenté
 * qu'après {@code events.scenarioRetrySeconds} ; la condition de l'étape, elle, est relue à chaque passage.
 *
 * <p>Déclaré par {@code RegisterSpaceEvent.scenario} ou par un data pack
 * ({@code data/<namespace>/eriniumspace/scenarios/<nom>.json}), qui l'emporte à identifiant égal ; démarré par
 * {@link EventService#startScenario} ou {@code /space scenario start}.
 *
 * @param id    son identifiant, écrit dans les sauvegardes
 * @param steps ses étapes, au moins une
 */
public record Scenario(Id id, List<Scenario.Step> steps) {

    /**
     * Vérifie et copie les valeurs.
     *
     * @param id    l'identifiant
     * @param steps les étapes
     */
    public Scenario {
        Objects.requireNonNull(id, "id");
        steps = List.copyOf(steps);
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("a scenario has at least one step");
        }
    }

    /**
     * Une étape.
     *
     * @param type         le type d'événement
     * @param delaySeconds les secondes d'univers d'attente avant elle
     * @param condition    ce qui doit tenir pour qu'elle parte ; tant que c'est faux, le scénario attend
     */
    public record Step(Id type, long delaySeconds, EventCondition condition) {

        /**
         * Vérifie les valeurs.
         *
         * @param type         le type d'événement
         * @param delaySeconds le délai, positif ou nul
         * @param condition    la condition
         */
        public Step {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(condition, "condition");
            if (delaySeconds < 0) {
                throw new IllegalArgumentException("a delay cannot be negative, got " + delaySeconds);
            }
        }

        /**
         * Sans condition.
         *
         * @param type         le type d'événement
         * @param delaySeconds le délai, positif ou nul
         */
        public Step(Id type, long delaySeconds) {
            this(type, delaySeconds, context -> true);
        }
    }
}
