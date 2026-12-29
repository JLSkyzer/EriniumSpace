package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.Id;
import java.util.List;
import java.util.Objects;

/**
 * Une suite d'événements : chaque étape part, son délai écoulé depuis la fin de la précédente (depuis le démarrage du
 * scénario pour la première), dès que sa condition et celles de son type tiennent. La progression est sauvegardée. Il
 * peut avoir plusieurs déroulements à la fois ({@link ScenarioStart}).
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
     * @param keepPlace    son événement prend la place de celui de l'étape précédente, et non celle de son type
     * @param keepData     son événement prend les données de celui de l'étape précédente, telles qu'elles sont à sa fin
     */
    public record Step(Id type, long delaySeconds, EventCondition condition, boolean keepPlace, boolean keepData) {

        /**
         * Vérifie les valeurs.
         *
         * @param type         le type d'événement
         * @param delaySeconds le délai, positif ou nul
         * @param condition    la condition
         * @param keepPlace    garde la place
         * @param keepData     garde les données
         */
        public Step {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(condition, "condition");
            if (delaySeconds < 0) {
                throw new IllegalArgumentException("a delay cannot be negative, got " + delaySeconds);
            }
        }

        /**
         * Qui ne garde rien de la précédente.
         *
         * @param type         le type d'événement
         * @param delaySeconds le délai, positif ou nul
         * @param condition    la condition
         */
        public Step(Id type, long delaySeconds, EventCondition condition) {
            this(type, delaySeconds, condition, false, false);
        }

        /** {@return la même, qui prend la place de l'événement précédent} */
        public Step keepingPlace() {
            return new Step(type, delaySeconds, condition, true, keepData);
        }

        /** {@return la même, qui prend les données de l'événement précédent} */
        public Step keepingData() {
            return new Step(type, delaySeconds, condition, keepPlace, true);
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
