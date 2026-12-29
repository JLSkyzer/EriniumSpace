package fr.eriniumgroup.space.example;

import net.minecraftforge.common.ForgeConfigSpec;

/** Les réglages du contenu de l'exemple. */
public final class ExampleConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.IntValue MAX_STATIONS;
    public static final ForgeConfigSpec.IntValue SITE_LIFETIME_SECONDS;
    public static final ForgeConfigSpec.IntValue SITE_BUILD_WAIT_SECONDS;
    public static final ForgeConfigSpec.IntValue SITE_BLOCKS_PER_SECOND;
    public static final ForgeConfigSpec.DoubleValue STATION_GRAVITY;
    public static final ForgeConfigSpec.DoubleValue STORM_SIEVERTS_PER_HOUR;
    public static final ForgeConfigSpec.IntValue SHOWER_METEORS;
    public static final ForgeConfigSpec.DoubleValue RADIATION_WARNING_FLOOR;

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
        STATION_GRAVITY = builder.comment("Gravity in a station, a shuttle cabin and on the observation deck, in m/s2.",
                "Their air is the example's too: without it a player there would have the thin air of the orbit.")
                .defineInRange("stationGravity", 9.81, 0, 100);
        STORM_SIEVERTS_PER_HOUR = builder.comment("Radiation a solar storm of full strength adds, in sieverts per hour,",
                "less what the magnetic shield of the nearest body stops.")
                .defineInRange("stormSievertsPerHour", 1.8, 0, 1e6);
        SHOWER_METEORS = builder.comment("Meteors of one meteor shower, dropped near a player on Luna or Cinder.")
                .defineInRange("showerMeteors", 5, 0, 100);
        RADIATION_WARNING_FLOOR = builder.comment("Under this radiation, in sieverts per hour, a player is not warned:",
                "the background of an airless moon would otherwise keep saying \"Radiation! Dose 0.0 mSv\".")
                .defineInRange("radiationWarningSievertsPerHour", 0.001, 0, 1e6);
        SPEC = builder.build();
    }

    private ExampleConfig() {
    }
}
