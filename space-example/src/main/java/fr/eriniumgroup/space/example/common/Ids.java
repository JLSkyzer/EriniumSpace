package fr.eriniumgroup.space.example.common;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/** Les noms de ce que l'exemple déclare. */
public final class Ids {
    /** La dimension spatiale et l'espace à parcelles qui la découpe ({@code eriniumspace/spaces/space.json}). */
    public static final Id SPACE = id("space");
    public static final ResourceKey<Level> SPACE_LEVEL =
            ResourceKey.create(Registries.DIMENSION, location(SPACE));
    /** La hauteur du plancher des quais, la même que {@code floor_y} dans le fichier de l'espace. */
    public static final int FLOOR_Y = 96;
    /** Le côté d'une parcelle, le même que {@code cell_size}. */
    public static final int CELL_SIZE = 512;

    public static final Id SHUTTLE = id("shuttle");
    /** The skiff: a two-seat craft flown through AxionEngine (its definition has the same name). */
    public static final Id SKIFF = id("skiff");

    public static final Id STATION = id("station");
    public static final Id SITE = id("site");
    public static final Id CABIN = id("cabin");
    public static final Id DECK = id("deck");
    public static final Id LANDING = id("landing_pad");

    /** Un objet libre : une sonde qu'on laisse en orbite. */
    public static final Id PROBE = id("probe");
    /** Type de destination d'un lieu à découvrir ; sa clé est un {@link SiteKey}. */
    public static final Id PLACE = id("site");
    /** Type qui ne désigne aucun lieu : il sert à proposer des destinations sur la carte. */
    public static final Id CHART = id("chart");

    public static final Id COMET = id("comet");
    public static final Id SOLAR_STORM = id("solar_storm");
    public static final Id WRECK = id("wreck");
    public static final Id METEOR_ALERT = id("meteor_alert");
    public static final Id METEOR_SHOWER = id("meteor_shower");
    public static final Id METEOR = id("meteor");

    /** L'effet de passage d'une navette qui quitte un astre. */
    public static final Id ASCENT = id("ascent");

    private Ids() {
    }

    public static Id id(String path) {
        return new Id(EriniumSpaceExample.ID, path);
    }

    public static Id of(ResourceLocation location) {
        return new Id(location.getNamespace(), location.getPath());
    }

    public static Id of(ResourceKey<Level> level) {
        return of(level.location());
    }

    public static ResourceLocation location(Id id) {
        return ResourceLocation.fromNamespaceAndPath(id.namespace(), id.path());
    }

    public static ResourceKey<Level> level(Id dimension) {
        return ResourceKey.create(Registries.DIMENSION, location(dimension));
    }
}
