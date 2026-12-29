package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;

/**
 * Comment un scénario est démarré. Un même scénario peut avoir autant de déroulements en cours que de noms.
 *
 * @param instance le nom de ce déroulement, vide pour le déroulement habituel
 * @param anchor   la place de tous les événements de ses étapes, au lieu de celle de leur type ; vide : voir
 *                 {@link Scenario.Step#keepPlace}
 * @param data     leurs données, de même
 */
public record ScenarioStart(String instance, Optional<Anchor> anchor, Optional<CompoundTag> data) {
    /** Le déroulement habituel, sans place ni données imposées. */
    public static final ScenarioStart DEFAULT = new ScenarioStart("", Optional.empty(), Optional.empty());

    /**
     * Vérifie et copie.
     *
     * @param instance le nom
     * @param anchor   la place
     * @param data     les données, copiées
     */
    public ScenarioStart {
        Objects.requireNonNull(instance, "instance");
        Objects.requireNonNull(anchor, "anchor");
        data = data.map(CompoundTag::copy);
    }

    /**
     * {@return le déroulement de ce nom}
     *
     * @param instance le nom : une ville, un joueur, un lieu...
     */
    public static ScenarioStart named(String instance) {
        return new ScenarioStart(instance, Optional.empty(), Optional.empty());
    }

    /**
     * {@return le même, à cette place}
     *
     * @param place la place
     */
    public ScenarioStart at(Anchor place) {
        return new ScenarioStart(instance, Optional.of(place), data);
    }

    /**
     * {@return le même, avec ces données}
     *
     * @param content les données, copiées
     */
    public ScenarioStart with(CompoundTag content) {
        return new ScenarioStart(instance, anchor, Optional.of(content));
    }
}
