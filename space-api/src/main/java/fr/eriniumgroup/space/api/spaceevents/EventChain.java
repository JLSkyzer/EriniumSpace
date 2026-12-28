package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/**
 * L'événement qu'un autre entraîne en se terminant ({@link SpaceEventType#onEnd}). La condition est jugée à la fin du
 * premier : fausse, rien ne suit. Ce qui reste (le type et son délai) est sauvegardé jusqu'au départ, où les conditions
 * du type entraîné sont jugées à leur tour.
 *
 * @param type         le type à déclencher
 * @param delaySeconds après combien de secondes d'univers
 * @param condition    ce qui doit tenir à la fin du premier
 */
public record EventChain(Id type, long delaySeconds, EventCondition condition) {

    /**
     * Vérifie les valeurs.
     *
     * @param type         le type à déclencher
     * @param delaySeconds le délai, positif ou nul
     * @param condition    la condition
     */
    public EventChain {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(condition, "condition");
        if (delaySeconds < 0) {
            throw new IllegalArgumentException("a delay cannot be negative, got " + delaySeconds);
        }
    }

    /**
     * Sans condition.
     *
     * @param type         le type à déclencher
     * @param delaySeconds le délai, positif ou nul
     */
    public EventChain(Id type, long delaySeconds) {
        this(type, delaySeconds, context -> true);
    }
}
