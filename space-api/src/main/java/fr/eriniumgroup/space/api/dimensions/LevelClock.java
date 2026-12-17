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
     * {@return l'heure du jour, en ticks de Minecraft}
     *
     * @param level        le monde
     * @param universeTime l'heure de l'univers en secondes
     * @param params       les paramètres donnés au monde
     */
    long dayTime(ServerLevel level, double universeTime, CompoundTag params);
}
