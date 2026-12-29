package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.Id;
import java.util.Collection;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Les événements spatiaux du serveur. */
public interface EventService {

    /**
     * {@return une demande d'événement, à compléter}
     *
     * @param type le type
     * @throws IllegalArgumentException si le type est inconnu
     */
    EventRequest request(Id type);

    /**
     * {@return l'événement déclenché maintenant, avec la place et les données du type}
     *
     * @param type le type
     */
    default SpaceEvent start(Id type) {
        return request(type).start();
    }

    /**
     * {@return {@code true} si un événement en cours ou programmé a été arrêté}
     *
     * @param id l'événement
     */
    boolean end(UUID id);

    /**
     * {@return l'événement de cet identifiant, en cours, programmé ou dans l'historique}
     *
     * @param id l'identifiant
     */
    Optional<SpaceEvent> get(UUID id);

    /** {@return les événements en cours} */
    Collection<SpaceEvent> active();

    /** {@return les événements programmés} */
    Collection<SpaceEvent> scheduled();

    /** {@return les derniers événements terminés, autant que la configuration en garde} */
    Collection<SpaceEvent> history();

    /**
     * {@return l'événement avec ces données}
     *
     * @param id   l'événement, en cours ou programmé
     * @param data les données, copiées
     * @throws IllegalArgumentException s'il n'est ni l'un ni l'autre
     */
    SpaceEvent setData(UUID id, CompoundTag data);

    /**
     * {@return l'heure d'univers de la dernière fin d'un événement de ce type, vide si aucun ne s'est terminé} Gardée
     * même quand l'historique l'a oublié.
     *
     * @param type le type
     */
    OptionalDouble lastEnd(Id type);

    /**
     * {@return combien d'événements de ce type une condition a empêché de commencer depuis le démarrage}
     *
     * @param type le type
     */
    long skippedByCondition(Id type);

    /**
     * {@return l'événement avec cette fin} Le prolonge ou l'écourte ; une fin passée le termine au prochain tour.
     *
     * @param id   l'événement, en cours ou programmé
     * @param time l'heure d'univers de sa fin, {@link Double#POSITIVE_INFINITY} pour qu'il dure jusqu'à son arrêt
     * @throws IllegalArgumentException s'il n'est ni en cours ni programmé, ou si cette fin précède son début
     */
    SpaceEvent setEnd(UUID id, double time);

    /**
     * {@return le scénario démarré, à sa première étape} Son déroulement habituel.
     *
     * @param scenario son identifiant
     * @throws IllegalArgumentException si aucun mod ni data pack ne le déclare
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException s'il est déjà en cours ({@code IN_USE})
     */
    default ScenarioProgress startScenario(Id scenario) {
        return startScenario(scenario, ScenarioStart.DEFAULT);
    }

    /**
     * {@return le déroulement démarré, à sa première étape}
     *
     * @param scenario son identifiant
     * @param start    son nom, sa place et ses données
     * @throws IllegalArgumentException si aucun mod ni data pack ne le déclare, ou si la place est illisible
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si un déroulement de ce nom est déjà en cours
     *         ({@code IN_USE})
     */
    ScenarioProgress startScenario(Id scenario, ScenarioStart start);

    /**
     * {@return {@code true} si un déroulement de ce scénario a été arrêté} Tous le sont ; les événements de leurs étapes
     * continuent.
     *
     * @param scenario son identifiant
     */
    boolean stopScenario(Id scenario);

    /**
     * {@return {@code true} si ce déroulement a été arrêté}
     *
     * @param scenario le scénario
     * @param instance son nom, vide pour l'habituel
     */
    boolean stopScenario(Id scenario, String instance);

    /** {@return les scénarios en cours} */
    Collection<ScenarioProgress> scenarios();
}
