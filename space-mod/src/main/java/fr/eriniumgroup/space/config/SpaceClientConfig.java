package fr.eriniumgroup.space.config;

import net.minecraftforge.common.ForgeConfigSpec;

/** Les réglages du client, dans {@code eriniumspace-client.toml}. */
public final class SpaceClientConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue VACUUM_SOUND;
    public static final ForgeConfigSpec.DoubleValue SKY_WORLD_FLOOR;
    public static final ForgeConfigSpec.DoubleValue SKY_OBJECT_FLOOR;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.push("environment");
        builder.push("client");
        VACUUM_SOUND = builder.comment("In a vacuum, the sounds of the world are not heard. Music, records and the interface are.",
                "The server then tells this client the pressure around it.").define("vacuumSound", false);
        builder.comment("What is left of the sky by day under a thick air, told to the mods that draw it, from 0 to 1.",
                "Not measured: starting values.").push("sky");
        SKY_WORLD_FLOOR = builder.comment("Planets and moons.").defineInRange("worldFloor", 0.25, 0.0, 1.0);
        SKY_OBJECT_FLOOR = builder.comment("Everything else: background stars, asteroids, comets, stations.")
                .defineInRange("objectFloor", 0.0, 0.0, 1.0);
        builder.pop();
        builder.pop();
        builder.pop();
        SPEC = builder.build();
    }

    private SpaceClientConfig() {
    }
}
