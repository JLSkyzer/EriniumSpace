package fr.eriniumgroup.space.example.gametest;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.config.ConfigTracker;
import net.minecraftforge.fml.config.ModConfig;

/**
 * Les réglages que les essais de l'exemple changent, les siens ({@code ExampleConfig}) et ceux du moteur, qu'il ne peut
 * atteindre que par le fichier de réglages de Forge (l'exemple n'importe rien d'interne au moteur).
 *
 * <p>Même raison que {@code Settings} du moteur : Forge écrit chaque changement dans le fichier de réglages puis le relit, et une
 * relecture qui tombe entre deux changements d'un même tick redonne l'ancienne valeur. Chaque valeur voulue est donc reposée
 * à chaque tick tant qu'elle n'est pas rendue, et un essai attend {@link #settled()} (et un tick de plus) avant d'agir.
 */
public final class Cfg {
    private static final Map<ForgeConfigSpec.ConfigValue<?>, Object> WANTED = new LinkedHashMap<>();
    private static boolean listening;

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
        WANTED.put(value, wanted);
        enforce();
        listen();
    }

    /** Rend ce réglage à sa valeur d'origine. */
    public static <T> void release(ForgeConfigSpec.ConfigValue<T> value) {
        hold(value, value.getDefault());
    }

    /** Tous les réglages voulus sont en place. */
    public static boolean settled() {
        return WANTED.entrySet().stream().allMatch(entry -> entry.getValue().equals(entry.getKey().get()));
    }

    @SuppressWarnings("unchecked")
    private static void enforce() {
        WANTED.forEach((value, wanted) -> {
            if (!wanted.equals(value.get())) {
                ((ForgeConfigSpec.ConfigValue<Object>) value).set(wanted);
            }
        });
    }

    private static void listen() {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, TickEvent.ServerTickEvent.class, event -> {
                if (event.phase == TickEvent.Phase.START) {
                    enforce();
                }
            });
        }
    }
}
