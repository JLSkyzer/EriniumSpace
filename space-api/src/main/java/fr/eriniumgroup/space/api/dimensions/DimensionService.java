package fr.eriniumgroup.space.api.dimensions;

import fr.eriniumgroup.space.core.Id;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;

/** Les mondes créés pendant la partie. */
public interface DimensionService {

    /**
     * {@return le monde créé et chargé ; rouvert s'il avait déjà été créé}
     *
     * @param key  sa clé
     * @param stem son type et son générateur
     * @param seed sa graine
     */
    ServerLevel create(ResourceKey<Level> key, LevelStem stem, long seed);

    /**
     * Donne à un monde, créé par ce service ou non, l'heure du jour d'une horloge déclarée. Sauvegardé avec le monde.
     * Tant que le mod de l'horloge manque, le monde garde l'heure de Minecraft, et le réglage est conservé.
     *
     * @param key    le monde
     * @param clock  une {@link LevelClock} déclarée, {@code null} pour l'heure de Minecraft
     * @param params ses paramètres, copiés
     * @throws IllegalArgumentException si l'horloge n'est pas déclarée
     */
    void setClock(ResourceKey<Level> key, @Nullable Id clock, CompoundTag params);

    /**
     * Donne à un monde le temps d'une météo déclarée, avec les mêmes règles que {@link #setClock}.
     *
     * @param key     le monde
     * @param weather une {@link LevelWeather} déclarée, {@code null} pour celle de Minecraft
     * @param params  ses paramètres, copiés
     * @throws IllegalArgumentException si la météo n'est pas déclarée
     */
    void setWeather(ResourceKey<Level> key, @Nullable Id weather, CompoundTag params);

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
