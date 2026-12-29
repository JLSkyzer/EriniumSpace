package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.Id;
import java.util.Optional;
import java.util.UUID;

/**
 * Où en est un déroulement de scénario en cours. Instantané.
 *
 * @param scenario le scénario
 * @param instance le nom de ce déroulement, vide pour l'habituel
 * @param step     l'étape en cours ou attendue, à partir de zéro
 * @param steps    son nombre d'étapes, zéro si le mod ou le data pack qui le déclare est absent
 * @param event    l'événement de l'étape, vide tant qu'elle n'est pas partie
 */
public record ScenarioProgress(Id scenario, String instance, int step, int steps, Optional<UUID> event) {
}
