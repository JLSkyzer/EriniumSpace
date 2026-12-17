package fr.eriniumgroup.space.api.dimensions;

import java.util.Optional;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;

/** Les mondes créés pendant la partie. */
public interface DimensionService {

    /**
     * {@return le monde créé et chargé ; rouvert s'il avait déjà été créé}
     *
     * @param key   sa clé
     * @param stem  son type et son générateur
     * @param seed  sa graine
     * @param clock son heure du jour
     */
    ServerLevel create(ResourceKey<Level> key, LevelStem stem, long seed, LevelClock clock);

    /**
     * {@return {@code true} si le monde a été déchargé ; {@code false} s'il a encore des joueurs ou n'est pas chargé}
     *
     * @param key sa clé
     */
    boolean unload(ResourceKey<Level> key);

    /**
     * {@return le monde rechargé, vide s'il n'a pas été créé par ce service}
     *
     * @param key sa clé
     */
    Optional<ServerLevel> load(ResourceKey<Level> key);

    /**
     * {@return {@code true} si le monde a été retiré ; ses fichiers sont mis de côté, pas effacés}
     *
     * @param key sa clé
     */
    boolean remove(ResourceKey<Level> key);
}
