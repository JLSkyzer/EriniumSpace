package fr.eriniumgroup.space.example;

import net.minecraftforge.common.ForgeConfigSpec;

/** Les réglages d'affichage de l'exemple, dans {@code eriniumspace_example-client.toml}. */
public final class ExampleClientConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue REPLACE_SUN_AND_MOON;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.push("sky");
        REPLACE_SUN_AND_MOON = builder.comment("On the ground of a body, the sun and the moon of the game are replaced by the",
                "star and the moons of the universe. false: the sky of the game is kept, the neighbouring bodies are drawn",
                "over it.").define("replaceSunAndMoon", true);
        builder.pop();
        SPEC = builder.build();
    }

    private ExampleClientConfig() {
    }
}
