package fr.eriniumgroup.space.api.dimensions;

import net.minecraft.server.level.ServerLevel;

/** L'heure du jour d'un monde créé par le service, par exemple selon la rotation de son astre. */
@FunctionalInterface
public interface LevelClock {

    /**
     * {@return l'heure du jour, en ticks de Minecraft}
     *
     * @param level        le monde
     * @param universeTime l'heure de l'univers en secondes
     */
    long dayTime(ServerLevel level, double universeTime);
}
