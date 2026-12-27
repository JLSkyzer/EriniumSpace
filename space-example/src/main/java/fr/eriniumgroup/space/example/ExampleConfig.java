package fr.eriniumgroup.space.example;

import net.minecraftforge.common.ForgeConfigSpec;

/** Les réglages du contenu de l'exemple. */
public final class ExampleConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.IntValue MAX_STATIONS;
    public static final ForgeConfigSpec.IntValue SITE_LIFETIME_SECONDS;
    public static final ForgeConfigSpec.IntValue SITE_BUILD_WAIT_SECONDS;
    public static final ForgeConfigSpec.IntValue SITE_BLOCKS_PER_SECOND;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        MAX_STATIONS = builder.comment("Stations one player can own.")
                .defineInRange("maxStationsPerPlayer", 3, 0, 1000);
        SITE_LIFETIME_SECONDS = builder.comment("Universe seconds a visited asteroid or wreck lasts when nobody "
                + "mined or built anything on it.").defineInRange("siteLifetimeSeconds", 604_800, 60, 1_000_000_000);
        SITE_BUILD_WAIT_SECONDS = builder.comment("Real seconds a new asteroid or wreck waits for its chunks and for the engine to",
                "accept its placement (a zone another job holds, a limit of the engine reached) before the visit is given up:",
                "the place is then forgotten, the visitors stay aboard and the next visit tries again. Not measured: a",
                "starting value.").defineInRange("siteBuildWaitSeconds", 30, 1, 3600);
        SITE_BLOCKS_PER_SECOND = builder.comment("Blocks per second at which an asteroid or a wreck is placed, 0 for as fast as",
                "the engine allows (structures.blocksPerTick and structures.nanosPerTick). A slower pace shows the place",
                "being built and is what the dedicated-server check uses to stop a server in the middle of one.")
                .defineInRange("siteBlocksPerSecond", 0, 0, 1_000_000);
        SPEC = builder.build();
    }

    private ExampleConfig() {
    }
}
