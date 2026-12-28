package fr.eriniumgroup.space.config;

import net.minecraftforge.common.ForgeConfigSpec;

/** Les réglages du client, dans {@code eriniumspace-client.toml}. */
public final class SpaceClientConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue VACUUM_SOUND;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.push("environment");
        builder.push("client");
        VACUUM_SOUND = builder.comment("In a vacuum, the sounds of the world are not heard. Music, records and the interface are.",
                "The server then tells this client the pressure around it.").define("vacuumSound", false);
        builder.pop();
        builder.pop();
        SPEC = builder.build();
    }

    private SpaceClientConfig() {
    }
}
