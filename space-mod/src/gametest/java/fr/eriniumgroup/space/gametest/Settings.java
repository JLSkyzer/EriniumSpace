package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.config.SpaceConfig;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * Les réglages que les essais changent. Forge enregistre chaque changement dans le fichier de réglages, puis relit ce
 * fichier quand il change : une relecture qui tombe entre deux changements d'un même tick redonne l'ancienne valeur
 * (observé : joinDistance restée à sa valeur d'essai après la remise en place). Chaque valeur voulue est donc reposée à
 * chaque tick tant qu'elle n'est pas rendue.
 */
final class Settings {
    private static final List<ForgeConfigSpec.DoubleValue> TOUCHED = List.of(SpaceConfig.JOIN_DISTANCE,
            SpaceConfig.SPLIT_DISTANCE, SpaceConfig.RECENTER_RADIUS, SpaceConfig.RECENTER_HEIGHT,
            SpaceConfig.DOCK_REACH);
    private static final Map<ForgeConfigSpec.DoubleValue, Double> WANTED = new LinkedHashMap<>();
    private static boolean listening;

    private Settings() {
    }

    /** Tous les réglages d'essai à leur valeur d'origine : un essai tombé ne laisse rien au suivant. */
    static void reset() {
        WANTED.clear();
        TOUCHED.forEach(value -> WANTED.put(value, value.getDefault()));
        enforce();
        listen();
    }

    static void hold(ForgeConfigSpec.DoubleValue value, double wanted) {
        WANTED.put(value, wanted);
        enforce();
        listen();
    }

    static void release(ForgeConfigSpec.DoubleValue value) {
        hold(value, value.getDefault());
    }

    private static void enforce() {
        WANTED.forEach((value, wanted) -> {
            if (value.get().doubleValue() != wanted) {
                value.set(wanted);
            }
        });
    }

    private static void listen() {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, TickEvent.ServerTickEvent.class,
                    event -> {
                        if (event.phase == TickEvent.Phase.START) {
                            enforce();
                        }
                    });
        }
    }
}
