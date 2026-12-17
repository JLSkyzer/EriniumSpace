package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import java.util.OptionalDouble;

/**
 * Ce qu'un data pack change à un type d'événement déclaré par le code.
 *
 * @param enabled  {@code false} : plus aucun déclenchement spontané ; les demandes d'un mod restent servies
 * @param interval vide : celui du type
 * @param duration vide : celle du type
 */
public record EventOverride(Id type, boolean enabled, OptionalDouble interval, OptionalDouble duration) {
}
