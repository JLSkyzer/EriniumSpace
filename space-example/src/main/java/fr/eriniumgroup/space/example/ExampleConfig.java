package fr.eriniumgroup.space.example;

import net.minecraftforge.common.ForgeConfigSpec;

/** Les réglages du contenu de l'exemple. */
public final class ExampleConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.IntValue MAX_STATIONS;
    public static final ForgeConfigSpec.IntValue SITE_LIFETIME_SECONDS;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        MAX_STATIONS = builder.comment("Stations one player can own.")
                .defineInRange("maxStationsPerPlayer", 3, 0, 1000);
        SITE_LIFETIME_SECONDS = builder.comment("Universe seconds a visited asteroid or wreck lasts when nobody "
                + "mined or built anything on it.").defineInRange("siteLifetimeSeconds", 604_800, 60, 1_000_000_000);
        SPEC = builder.build();
    }

    private ExampleConfig() {
    }
}
