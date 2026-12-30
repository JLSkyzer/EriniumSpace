package fr.eriniumgroup.space.core.dimensions;

import fr.eriniumgroup.space.core.Id;
import java.util.Arrays;
import java.util.Objects;

/**
 * Ce que le moteur garde d'un monde : de quoi le rouvrir, et les lois qui lui donnent son jour et son temps.
 *
 * @param key       la clé du monde
 * @param origin    d'où il vient
 * @param phase     où il en est
 * @param seed      sa graine
 * @param stem      son type et son générateur écrits par le codec de Minecraft, vide pour un monde de data pack
 * @param clock     la loi de son jour, ou {@code null} : l'heure de Minecraft
 * @param weather   la loi de son temps, ou {@code null} : celui de Minecraft
 * @param levelData ses données de monde propres (heure, point d'apparition, pluie), opaques, vides s'il n'en a pas
 * @param aside     le dossier où ses fichiers ont été mis de côté au retrait, vide sinon
 * @param createdAt l'heure de l'univers (secondes) à laquelle le moteur l'a connu
 */
public record DimensionRecord(Id key, Origin origin, Phase phase, long seed, byte[] stem, Law clock, Law weather,
        byte[] levelData, String aside, double createdAt) {
    /**
     * Copie les octets.
     *
     * @throws IllegalArgumentException si le temps n'est pas un nombre, ou si un monde de data pack a un {@code stem}
     */
    public DimensionRecord {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(aside, "aside");
        if (Double.isNaN(createdAt)) {
            throw new IllegalArgumentException("a creation time cannot be NaN");
        }
        if (origin == Origin.DATAPACK && stem.length != 0) {
            throw new IllegalArgumentException("a datapack world has no stem of its own: " + key);
        }
        stem = stem.clone();
        levelData = levelData.clone();
    }

    @Override
    public byte[] stem() {
        return stem.clone();
    }

    @Override
    public byte[] levelData() {
        return levelData.clone();
    }

    /**
     * @param value la nouvelle phase
     * @return une copie à cette phase
     */
    public DimensionRecord withPhase(Phase value) {
        return new DimensionRecord(key, origin, value, seed, stem, clock, weather, levelData, aside, createdAt);
    }

    /**
     * @param value le stem tel que Minecraft l'écrit
     * @return une copie avec ce stem
     */
    public DimensionRecord withStem(byte[] value) {
        return new DimensionRecord(key, origin, phase, seed, value, clock, weather, levelData, aside, createdAt);
    }

    /**
     * @param value la nouvelle graine
     * @return une copie avec cette graine
     */
    public DimensionRecord withSeed(long value) {
        return new DimensionRecord(key, origin, phase, value, stem, clock, weather, levelData, aside, createdAt);
    }

    /**
     * @param value la loi du jour, {@code null} pour l'heure de Minecraft
     * @return une copie avec cette loi
     */
    public DimensionRecord withClock(Law value) {
        return new DimensionRecord(key, origin, phase, seed, stem, value, weather, levelData, aside, createdAt);
    }

    /**
     * @param value la loi du temps, {@code null} pour celui de Minecraft
     * @return une copie avec cette loi
     */
    public DimensionRecord withWeather(Law value) {
        return new DimensionRecord(key, origin, phase, seed, stem, clock, value, levelData, aside, createdAt);
    }

    /**
     * @param value les données de monde propres
     * @return une copie avec ces données
     */
    public DimensionRecord withLevelData(byte[] value) {
        return new DimensionRecord(key, origin, phase, seed, stem, clock, weather, value, aside, createdAt);
    }

    /**
     * @param value le dossier mis de côté
     * @return une copie avec ce dossier
     */
    public DimensionRecord withAside(String value) {
        return new DimensionRecord(key, origin, phase, seed, stem, clock, weather, levelData, value, createdAt);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof DimensionRecord r && key.equals(r.key) && origin == r.origin && phase == r.phase
                && seed == r.seed && Arrays.equals(stem, r.stem) && Objects.equals(clock, r.clock)
                && Objects.equals(weather, r.weather) && Arrays.equals(levelData, r.levelData)
                && aside.equals(r.aside) && Double.compare(createdAt, r.createdAt) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, origin, phase, seed, Arrays.hashCode(stem), clock, weather,
                Arrays.hashCode(levelData), aside, createdAt);
    }

    @Override
    public String toString() {
        return "DimensionRecord[" + key + " " + origin + " " + phase + " seed " + seed + "]";
    }
}
