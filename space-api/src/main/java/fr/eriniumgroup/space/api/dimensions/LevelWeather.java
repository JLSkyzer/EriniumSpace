package fr.eriniumgroup.space.api.dimensions;

import fr.eriniumgroup.space.api.DataType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * Le temps qu'il fait dans un monde. S'enregistre par {@code RegisterSpaceEvent.levelWeather} ; comme
 * {@link LevelClock}, un monde n'en sauvegarde que l'identifiant et les paramètres. Fil du serveur.
 */
public interface LevelWeather extends DataType {

    /**
     * La pluie et l'orage, de 0 (rien) à 1.
     *
     * @param rain    la pluie
     * @param thunder l'orage
     */
    record Conditions(float rain, float thunder) {
    }

    /**
     * {@return le temps qu'il fait ; Minecraft ne distingue que « il pleut » et « il y a de l'orage », vrais à partir de
     * 0,5} Appelé tous les {@code dimensions.weatherTicks} ticks ; si l'appel lève, le monde suit la météo de
     * Minecraft et l'erreur est journalisée une fois par minute.
     *
     * @param level        le monde
     * @param universeTime l'heure de l'univers en secondes
     * @param params       les paramètres donnés au monde
     */
    Conditions at(ServerLevel level, double universeTime, CompoundTag params);
}
