package fr.eriniumgroup.space.api.dimensions;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Ce que le moteur sait d'un monde.
 *
 * @param key     le monde
 * @param origin  d'où il vient
 * @param phase   où il en est
 * @param seed    sa graine : celle que {@code ServerLevel.getSeed()} rend, qui est la graine du monde de Minecraft tant
 *                que le moteur n'en a pas donné une autre
 * @param clock   le nom de la loi qui règle son jour, même si le mod qui la déclare est absent ; vide : l'heure de
 *                Minecraft
 * @param weather le nom de la loi qui règle son temps, avec les mêmes règles
 */
public record DimensionInfo(ResourceKey<Level> key, Origin origin, Phase phase, long seed, Optional<Id> clock,
        Optional<Id> weather) {

    /** D'où vient un monde. */
    public enum Origin {
        /** Déclaré par un data pack : Minecraft le charge, le moteur ne le décharge ni ne le retire jamais. */
        DATAPACK,
        /** Créé en cours de partie par le moteur. */
        CREATED
    }

    /** Où en est la vie d'un monde. */
    public enum Phase {
        /** En cours de création. */
        CREATING,
        /** Chargé. */
        LOADED,
        /** Déchargé, ses fichiers sont là. */
        UNLOADED,
        /** En cours de retrait. */
        REMOVING,
        /** Retiré : ses fichiers sont mis de côté, la clé peut resservir. */
        REMOVED
    }

    /**
     * Refuse une valeur absente.
     *
     * @param key     le monde
     * @param origin  d'où il vient
     * @param phase   où il en est
     * @param seed    sa graine
     * @param clock   la loi de son jour, vide pour l'heure de Minecraft
     * @param weather la loi de son temps, vide pour celui de Minecraft
     */
    public DimensionInfo {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(weather, "weather");
    }
}
