package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;

/**
 * L'événement qu'un autre entraîne en se terminant ({@link SpaceEventType#onEnd}). La condition est jugée à la fin du
 * premier : fausse, rien ne suit. Ce qui reste (le type et son délai) est sauvegardé jusqu'au départ, où les conditions
 * du type entraîné sont jugées à leur tour.
 *
 * @param type         le type à déclencher
 * @param delaySeconds après combien de secondes d'univers
 * @param condition    ce qui doit tenir à la fin du premier
 * @param anchor       la place du suivant, au lieu de celle de son type ; sauvegardée avec lui
 * @param data         ses données, de même
 */
public record EventChain(Id type, long delaySeconds, EventCondition condition, Optional<Anchor> anchor,
        Optional<CompoundTag> data) {

    /**
     * Vérifie les valeurs.
     *
     * @param type         le type à déclencher
     * @param delaySeconds le délai, positif ou nul
     * @param condition    la condition
     * @param anchor       la place
     * @param data         les données, copiées
     */
    public EventChain {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(anchor, "anchor");
        data = data.map(CompoundTag::copy);
        if (delaySeconds < 0) {
            throw new IllegalArgumentException("a delay cannot be negative, got " + delaySeconds);
        }
    }

    /**
     * Sans place ni données.
     *
     * @param type         le type à déclencher
     * @param delaySeconds le délai, positif ou nul
     * @param condition    la condition
     */
    public EventChain(Id type, long delaySeconds, EventCondition condition) {
        this(type, delaySeconds, condition, Optional.empty(), Optional.empty());
    }

    /**
     * {@return le même enchaînement, qui donne cette place au suivant}
     *
     * @param place la place, par exemple celle de l'événement qui finit
     */
    public EventChain at(Anchor place) {
        return new EventChain(type, delaySeconds, condition, Optional.of(place), data);
    }

    /**
     * {@return le même enchaînement, qui donne ces données au suivant}
     *
     * @param content les données, copiées
     */
    public EventChain with(CompoundTag content) {
        return new EventChain(type, delaySeconds, condition, anchor, Optional.of(content));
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
