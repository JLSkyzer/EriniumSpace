package fr.eriniumgroup.space.api.weather;

import fr.eriniumgroup.space.core.Id;
import java.util.Map;

/**
 * Le temps d'un monde à un moment.
 *
 * @param raining    il pleut dans ce monde, au sens de Minecraft
 * @param thundering il y a de l'orage
 * @param intensity  la force de la pluie de Minecraft, de 0 à 1
 * @param custom     les grandeurs libres que le monde entier porte ({@code Environment.value}) : l'activité de son
 *                   étoile, le vent, la pluie et le mouillé que des mods posent (voir {@link SpaceWeatherService}), et
 *                   les leurs
 */
public record WeatherState(boolean raining, boolean thundering, double intensity, Map<Id, Double> custom) {

    /**
     * @param raining    il pleut
     * @param thundering il y a de l'orage
     * @param intensity  la force de la pluie
     * @param custom     les grandeurs libres
     */
    public WeatherState {
        custom = Map.copyOf(custom);
    }
}
