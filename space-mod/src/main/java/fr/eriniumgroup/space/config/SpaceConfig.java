package fr.eriniumgroup.space.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * {@code serverconfig/eriniumspace-server.toml} : réglages d'un monde, envoyés aux clients. Rien n'est lu avant que
 * Forge ne l'ait chargé, à l'approche du démarrage du serveur. Chaque clé est décrite dans
 * {@code docs/CONFIGURATION.md}.
 */
public final class SpaceConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;

    public static final ForgeConfigSpec.ConfigValue<String> STORAGE_BACKEND;
    public static final ForgeConfigSpec.IntValue FLUSH_SECONDS;
    public static final ForgeConfigSpec.IntValue BACKUP_INTERVAL_MINUTES;
    public static final ForgeConfigSpec.IntValue BACKUPS_KEPT;

    public static final ForgeConfigSpec.IntValue EVENT_HISTORY;
    public static final ForgeConfigSpec.IntValue EVENT_CATCH_UP;

    public static final ForgeConfigSpec.IntValue DEFAULT_SPEED;
    public static final ForgeConfigSpec.IntValue MINIMUM_VOYAGE_SECONDS;
    public static final ForgeConfigSpec.IntValue OPERATOR_LEVEL;
    public static final ForgeConfigSpec.ConfigValue<String> DEFAULT_OWNER;

    /** 0 : sans limite. */
    public static final ForgeConfigSpec.IntValue VESSELS_PER_OWNER;
    public static final ForgeConfigSpec.IntValue RESEAT_SECONDS;
    /** 0 : sans limite. */
    public static final ForgeConfigSpec.IntValue REGIONS_PER_OWNER;

    public static final ForgeConfigSpec.DoubleValue MAX_CLOCK_RATE;
    public static final ForgeConfigSpec.ConfigValue<String> CLOCK_POLICY;

    public static final ForgeConfigSpec.BooleanValue PROTECTION;

    public static final ForgeConfigSpec.IntValue OBJECT_SECTOR_SIZE;
    public static final ForgeConfigSpec.IntValue SYNC_INTERVAL_TICKS;
    public static final ForgeConfigSpec.IntValue REQUESTS_PER_SECOND;
    public static final ForgeConfigSpec.IntValue DESTINATION_LISTS_PER_SECOND;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        ENABLED = builder.comment("false: the space features stay idle. Saved data is left untouched.")
                .define("enabled", true);

        builder.push("storage");
        STORAGE_BACKEND = builder.comment("Where space data is kept. If the backend named here is not registered or "
                + "cannot be opened, the server does not start.").define("backend", "eriniumspace:files");
        FLUSH_SECONDS = builder.comment("Real seconds between two grouped writes.")
                .defineInRange("flushSeconds", 30, 1, 3600);
        BACKUP_INTERVAL_MINUTES = builder.comment("Minutes between automatic backups, 0 to disable them.")
                .defineInRange("backupIntervalMinutes", 30, 0, 10_080);
        BACKUPS_KEPT = builder.defineInRange("backupsKept", 6, 1, 1000);
        builder.pop();

        builder.push("events");
        EVENT_HISTORY = builder.comment("Ended space events kept.").defineInRange("history", 200, 0, 100_000);
        EVENT_CATCH_UP = builder.comment("After a long stop, occurrences recreated per event type, "
                + "the current one included.").defineInRange("catchUp", 20, 1, 10_000);
        builder.pop();

        builder.push("travel");
        DEFAULT_SPEED = builder.comment("Metres per universe second of a voyage.")
                .defineInRange("defaultSpeed", 8000, 1, 1_000_000_000);
        MINIMUM_VOYAGE_SECONDS = builder.comment("Duration of the shortest voyage, in universe seconds.")
                .defineInRange("minimumSeconds", 30, 1, 86_400);
        builder.pop();

        builder.push("vessels");
        RESEAT_SECONDS = builder.comment("Seconds a player who was seated has to be seated again after rejoining,",
                "before leaving the crew. 0 keeps them aboard for ever.").defineInRange("reseatSeconds", 15, 0, 3600);
        builder.pop();

        builder.push("permissions");
        OPERATOR_LEVEL = builder.comment("Minecraft permission level that counts as operator for everything space: "
                + "acting on what others own and using the administration commands.")
                .defineInRange("operator_level", 2, 0, 4);
        DEFAULT_OWNER = builder.comment("Ownership provider of what a player creates, for example "
                + "eriniumspace:player or eriniumspace:team. A player the provider gives nothing keeps it.")
                .define("default_owner", "eriniumspace:player");
        builder.pop();

        builder.push("limits");
        VESSELS_PER_OWNER = builder.comment("Vehicles one owner may have, 0 for no limit.")
                .defineInRange("vesselsPerOwner", 0, 0, 1_000_000);
        REGIONS_PER_OWNER = builder.comment("Regions one owner may have, 0 for no limit.")
                .defineInRange("regionsPerOwner", 0, 0, 1_000_000);
        builder.pop();

        builder.push("objects");
        OBJECT_SECTOR_SIZE = builder.comment("Edge in metres of the sectors free objects are sorted in for searches. "
                + "It only changes how fast searches are.").defineInRange("sectorSize", 1024, 16, 1 << 24);
        builder.pop();

        builder.push("clients");
        SYNC_INTERVAL_TICKS = builder.comment("Ticks between two updates of what each player sees.")
                .defineInRange("syncIntervalTicks", 20, 1, 1200);
        REQUESTS_PER_SECOND = builder.comment("Request packets read per player and second.")
                .defineInRange("requestsPerSecond", 20, 1, 1000);
        DESTINATION_LISTS_PER_SECOND = builder.comment("Destination lists computed per player and second.")
                .defineInRange("destinationListsPerSecond", 4, 1, 1000);
        builder.pop();

        builder.push("clock");
        MAX_CLOCK_RATE = builder.comment("Highest number of universe seconds per real second.")
                .defineInRange("maxRate", 100_000d, 0d, 1e9);
        CLOCK_POLICY = builder.comment("Universe time while the server is stopped: eriniumspace:elapsed, "
                + "eriniumspace:paused, or a policy a mod registers.").define("policy", "eriniumspace:elapsed");
        builder.pop();

        builder.push("protection");
        PROTECTION = builder.comment("Keep closed parcel spaces (dimensions of eriniumspace/spaces/*.json) to "
                + "operators outside regions.")
                .define("enabled", true);
        builder.pop();

        SPEC = builder.build();
    }

    private SpaceConfig() {
    }
}
