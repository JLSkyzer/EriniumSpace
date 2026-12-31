package fr.eriniumgroup.space.example.gametest;

import com.electronwill.nightconfig.core.CommentedConfig;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ConfigTracker;
import net.minecraftforge.fml.config.ModConfig;

/**
 * Les réglages que les essais de l'exemple changent, les siens ({@code ExampleConfig}) et ceux du moteur, qu'il ne peut
 * atteindre que par le fichier de réglages de Forge (l'exemple n'importe rien d'interne au moteur).
 *
 * <p>Tenus en mémoire, comme ceux du moteur ({@code Settings}) : écrits dans leur fichier, Forge le relirait sur un autre
 * fil et remettrait l'ancienne valeur au milieu d'un tick.
 */
public final class Cfg {
    private static final Map<ForgeConfigSpec.ConfigValue<?>, Object> WANTED = new LinkedHashMap<>();
    private static boolean detached;

    private Cfg() {
    }

    /**
     * Un réglage du moteur, par son chemin ({@code structures.maxVolume}).
     *
     * @param path le chemin dans le fichier de réglages du serveur
     * @return le réglage
     */
    @SuppressWarnings("unchecked")
    public static ForgeConfigSpec.ConfigValue<Object> engine(String path) {
        for (ModConfig config : ConfigTracker.INSTANCE.configSets().get(ModConfig.Type.SERVER)) {
            if (config.getModId().equals("eriniumspace")) {
                Object spec = config.<ForgeConfigSpec>getSpec();
                Object value = ((ForgeConfigSpec) spec).getValues().get(path);
                if (value instanceof ForgeConfigSpec.ConfigValue<?> found) {
                    return (ForgeConfigSpec.ConfigValue<Object>) found;
                }
            }
        }
        throw new IllegalStateException("the engine has no setting " + path);
    }

    /** Pose ce réglage et le garde posé jusqu'à {@link #release}. */
    public static <T> void hold(ForgeConfigSpec.ConfigValue<T> value, T wanted) {
        detach();
        WANTED.put(value, wanted);
        value.set(wanted);
    }

    /** Rend ce réglage à sa valeur d'origine. */
    public static <T> void release(ForgeConfigSpec.ConfigValue<T> value) {
        hold(value, value.getDefault());
    }

    /** Tous les réglages voulus sont en place. */
    public static boolean settled() {
        return WANTED.entrySet().stream().allMatch(entry -> entry.getValue().equals(entry.getKey().get()));
    }

    /** Remplace les fichiers du serveur, sous les réglages, par des tables en mémoire aux valeurs d'origine. */
    private static void detach() {
        if (!detached) {
            detached = true;
            for (ModConfig config : ConfigTracker.INSTANCE.configSets().get(ModConfig.Type.SERVER)) {
                if (config.getModId().startsWith("eriniumspace")) {
                    Object said = config.<ForgeConfigSpec>getSpec();
                    ForgeConfigSpec spec = (ForgeConfigSpec) said;
                    CommentedConfig memory = CommentedConfig.inMemory();
                    spec.correct(memory);
                    spec.setConfig(memory);
                }
            }
        }
    }
}
