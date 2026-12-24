package fr.eriniumgroup.space.api.dimensions;

import fr.eriniumgroup.space.api.DataType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * L'heure du jour d'un monde, par exemple selon la rotation de son astre. S'enregistre par
 * {@code RegisterSpaceEvent.levelClock} : un monde ne sauvegarde que son identifiant et ses paramètres, et la retrouve
 * au redémarrage. Ses paramètres se convertissent comme des données ({@link #upgrade}). Fil du serveur.
 */
public interface LevelClock extends DataType {

    /**
     * {@return l'heure du jour, en ticks de Minecraft ; une valeur négative est ramenée à zéro, car Minecraft lit un
     * temps négatif comme « le jour est arrêté »} Appelé à chaque tick du serveur (réglable :
     * {@code dimensions.clockTicks}), donc sans coût notable ; si l'appel lève, le monde suit l'heure de Minecraft et
     * l'erreur est journalisée une fois par minute.
     *
     * @param level        le monde
     * @param universeTime l'heure de l'univers en secondes
     * @param params       les paramètres donnés au monde
     */
    long dayTime(ServerLevel level, double universeTime, CompoundTag params);
}
