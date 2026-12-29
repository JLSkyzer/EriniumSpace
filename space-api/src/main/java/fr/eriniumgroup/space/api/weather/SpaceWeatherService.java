package fr.eriniumgroup.space.api.weather;

import fr.eriniumgroup.space.core.Id;
import java.util.List;
import net.minecraft.server.level.ServerLevel;

/**
 * La météo de l'espace et des mondes. Fil du serveur uniquement.
 *
 * <p><b>Activité d'une étoile</b> : un nombre, 0 pour le calme, 1 pour le plus fort orage des lois du moteur (la loi ou
 * l'orage d'un mod peuvent aller au-delà), que donne sa loi
 * ({@code weather.solar} dans les réglages, {@code RegisterSpaceEvent.solarLaw}), relevé par les orages ajoutés
 * ({@link #boost}). La couche {@code eriniumspace:solar} des conditions l'applique aux lieux que cette étoile éclaire :
 * le rayonnement de l'étoile augmente, la température aussi si le serveur le règle, et la valeur libre
 * {@link #SOLAR_ACTIVITY} la dit (absente quand l'étoile est calme).
 *
 * <p><b>Vent, pluie, mouillé</b> : des valeurs libres des conditions, posées par un fournisseur, une zone ou une région
 * d'un mod. Le moteur ne les invente pas ; il les donne à AxionEngine pour ses engins.
 */
public interface SpaceWeatherService {

    /** L'activité de l'étoile qui éclaire un lieu, 0 ou plus. */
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
     * {@return l'activité de cette étoile maintenant, 0 ou plus} Un identifiant qu'aucun astre ne porte reçoit ce que
     * disent les réglages, comme toute étoile.
     *
     * @param star l'astre qui éclaire
     */
    double solarActivity(Id star);

    /**
     * Ajoute un orage : pendant {@code seconds} secondes d'univers, {@code amount} s'ajoute à ce que dit la loi de
     * l'étoile. Il se retire seul, et survit à un redémarrage. Des orages qui se recouvrent ne s'ajoutent pas entre eux :
     * le plus fort compte. Pour un orage qu'on veut régler ou arrêter seul, lui donner un nom
     * ({@link #boost(Id, Id, double, long)}).
     *
     * @param star    l'étoile
     * @param amount  ce qu'il ajoute, au-dessus de 0
     * @param seconds sa durée en secondes d'univers, au moins 1
     * @return faux si les orages de cette étoile ne peuvent être relus de la sauvegarde : rien n'est changé
     * @throws IllegalArgumentException si l'astre n'est pas dans l'univers, ou un nombre impossible
     */
    boolean boost(Id star, double amount, long seconds);

    /**
     * Ajoute un orage à un nom, à la place de celui que ce nom avait sur cette étoile : il se règle et s'arrête sans
     * toucher à ceux des autres.
     *
     * @param star    l'étoile
     * @param source  le nom de cet orage, dans l'espace de noms du mod
     * @param amount  ce qu'il ajoute, au-dessus de 0
     * @param seconds sa durée en secondes d'univers, au moins 1
     * @return faux si les orages de cette étoile ne peuvent être relus de la sauvegarde : rien n'est changé
     * @throws IllegalArgumentException si l'astre n'est pas dans l'univers, ou un nombre impossible
     */
    boolean boost(Id star, Id source, double amount, long seconds);

    /**
     * {@return {@code true} si l'orage de ce nom a été arrêté}
     *
     * @param star   l'étoile
     * @param source son nom
     */
    boolean cancelBoost(Id star, Id source);

    /**
     * {@return {@code true} si des orages ont été arrêtés} Tous ceux de cette étoile, nommés ou non ; sa loi reste.
     *
     * @param star l'étoile
     */
    boolean calm(Id star);

    /**
     * {@return les orages en cours sur cette étoile, le plus fort d'abord}
     *
     * @param star l'étoile
     */
    List<SolarBoost> boosts(Id star);

    /**
     * {@return le temps de ce monde}
     *
     * @param level le monde
     */
    WeatherState weatherAt(ServerLevel level);
}
