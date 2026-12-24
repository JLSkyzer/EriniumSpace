package fr.eriniumgroup.space.api.dimensions;

import fr.eriniumgroup.space.core.Id;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Le jour et le temps propres à chaque monde, et ce que le moteur sait des mondes. Fil du serveur. Le moteur change
 * l'heure et la météo d'un monde à chaque tick d'après sa loi ({@code dimensions.clockTicks},
 * {@code dimensions.weatherTicks}) ; les mondes que le moteur ne connaît pas gardent ceux de Minecraft.
 *
 * <p>L'Overworld garde toujours l'heure et la météo du jeu : toutes les autres dimensions en dépendent.
 */
public interface DimensionService {

    /**
     * Donne à un monde chargé, de data pack ou non, l'heure du jour d'une horloge déclarée. Sauvegardé : le monde la
     * retrouve au redémarrage. Tant que le mod de l'horloge manque, ou qu'elle lève, le monde suit l'heure de
     * Minecraft, et le réglage est conservé. Avec une horloge, dormir ne fait pas passer la nuit
     * ({@code dimensions.sleepSkipsClockedNights}).
     *
     * @param key    le monde
     * @param clock  une {@link LevelClock} déclarée, {@code null} pour revenir à l'heure de Minecraft
     * @param params ses paramètres, copiés
     * @throws IllegalArgumentException si le monde n'est pas chargé, si c'est l'Overworld, ou si l'horloge n'est pas
     *                                  déclarée
     */
    void setClock(ResourceKey<Level> key, @Nullable Id clock, CompoundTag params);

    /**
     * Donne à un monde chargé le temps d'une météo déclarée, avec les mêmes règles que {@link #setClock}.
     *
     * @param key     le monde
     * @param weather une {@link LevelWeather} déclarée, {@code null} pour revenir à celle de Minecraft
     * @param params  ses paramètres, copiés
     * @throws IllegalArgumentException si le monde n'est pas chargé, si c'est l'Overworld, si l'astre n'a pas de ciel
     *                                  (Minecraft ne fait pas de météo dans un monde sans ciel), ou si la météo n'est
     *                                  pas déclarée
     */
    void setWeather(ResourceKey<Level> key, @Nullable Id weather, CompoundTag params);

    /**
     * {@return ce que le moteur sait de ce monde ; vide s'il n'est ni chargé ni connu}
     *
     * @param key sa clé
     */
    Optional<DimensionInfo> info(ResourceKey<Level> key);

    /** {@return tous les mondes chargés et tous ceux que le moteur connaît, par clé} */
    List<DimensionInfo> all();
}
