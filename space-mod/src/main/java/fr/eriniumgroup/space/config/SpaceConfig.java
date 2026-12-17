package fr.eriniumgroup.space.config;

import net.minecraftforge.common.ForgeConfigSpec;

/** {@code config/eriniumspace-common.toml} : réglable par le moddeur et l'administrateur. */
public final class SpaceConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.IntValue SECTOR_SIZE;
    public static final ForgeConfigSpec.IntValue BACKUP_INTERVAL_MINUTES;
    public static final ForgeConfigSpec.IntValue BACKUPS_KEPT;
    public static final ForgeConfigSpec.IntValue EMPTY_SECTOR_GRACE_SECONDS;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        ENABLED = builder.comment("false: the space features stay idle. Saved data is left untouched.")
                .define("enabled", true);
        SECTOR_SIZE = builder.comment("Edge of a storage sector, in blocks. Fixed for a world once created.")
                .defineInRange("sectorSize", 256, 16, 1 << 20);
        BACKUP_INTERVAL_MINUTES = builder.comment("Minutes between automatic backups, 0 to disable them.")
                .defineInRange("backupIntervalMinutes", 30, 0, 10_080);
        BACKUPS_KEPT = builder.defineInRange("backupsKept", 6, 1, 1000);
        EMPTY_SECTOR_GRACE_SECONDS = builder.comment("Universe seconds an emptied sector is kept before deletion.")
                .defineInRange("emptySectorGraceSeconds", 600, 0, 31_536_000);
        SPEC = builder.build();
    }

    private SpaceConfig() {
    }
}
