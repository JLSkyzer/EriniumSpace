package fr.eriniumgroup.space.api.weather;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.server.level.ServerLevel;

/**
 * La météo de l'espace et des mondes. Fil du serveur uniquement.
 *
 * <p><b>Activité d'une étoile</b> : un nombre de 0 (calme) à 1 (le plus fort orage), que donne sa loi
 * ({@code weather.solar} dans les réglages, {@code RegisterSpaceEvent.solarLaw}), relevé par les orages ajoutés
 * ({@link #boost}). La couche {@code eriniumspace:solar} des conditions l'applique aux lieux que cette étoile éclaire :
 * le rayonnement de l'étoile augmente, la température aussi si le serveur le règle, et la valeur libre
 * {@link #SOLAR_ACTIVITY} la dit (absente quand l'étoile est calme).
 *
 * <p><b>Vent, pluie, mouillé</b> : des valeurs libres des conditions, posées par un fournisseur, une zone ou une région
 * d'un mod. Le moteur ne les invente pas ; il les donne à AxionEngine pour ses engins.
 */
public interface SpaceWeatherService {

    /** L'activité de l'étoile qui éclaire un lieu, de 0 à 1. */
    Id SOLAR_ACTIVITY = new Id("eriniumspace", "solar_activity");
    /** Le vent le long de x, en m/s. */
    Id WIND_X = new Id("eriniumspace", "wind_x");
    /** Le vent le long de y, en m/s. */
    Id WIND_Y = new Id("eriniumspace", "wind_y");
    /** Le vent le long de z, en m/s. */
    Id WIND_Z = new Id("eriniumspace", "wind_z");
    /** La pluie, de 0 à 1. */
    Id RAIN = new Id("eriniumspace", "rain");
    /** Le mouillé du sol, de 0 à 1. */
    Id WET = new Id("eriniumspace", "wet");

    /**
     * {@return l'activité de cette étoile maintenant, de 0 à 1} Un identifiant qu'aucun astre ne porte reçoit ce que
     * disent les réglages, comme toute étoile.
     *
     * @param star l'astre qui éclaire
     */
    double solarActivity(Id star);

    /**
     * Ajoute un orage : pendant {@code seconds} secondes d'univers, {@code amount} s'ajoute à ce que dit la loi de
     * l'étoile, le total restant dans [0 ; 1]. Il se retire seul, et survit à un redémarrage. Des orages qui se
     * recouvrent ne s'ajoutent pas entre eux : le plus fort compte. Pour un orage qu'on veut pouvoir arrêter, en ajouter
     * de courts tant qu'il dure.
     *
     * @param star    l'étoile
     * @param amount  ce qu'il ajoute, au-dessus de 0 ; au-dessus de 1 compte pour 1
     * @param seconds sa durée en secondes d'univers, au moins 1
     * @return faux si les orages de cette étoile ne peuvent être relus de la sauvegarde : rien n'est changé
     * @throws IllegalArgumentException si l'astre n'est pas dans l'univers, ou un nombre impossible
     */
    boolean boost(Id star, double amount, long seconds);

    /**
     * {@return le temps de ce monde}
     *
     * @param level le monde
     */
    WeatherState weatherAt(ServerLevel level);
}
