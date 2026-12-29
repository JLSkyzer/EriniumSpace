package fr.eriniumgroup.space.core.environment;

/**
 * How much of what is up there can be seen from the ground: by day under a thick air the sky hides the faint things and
 * pales the bright ones. It is a number for whoever draws the sky: nothing else in the engine depends on it.
 *
 * <p>An implementation is stateless. It is asked every frame on the client, so it is cheap. A body that names no law has
 * {@link BuiltinSkyVisibility#standard()}.
 */
public interface SkyVisibility {

    /**
     * {@return from 0 (hidden) to 1 (as clear as from space)}
     *
     * @param starElevation the height of the star above the local horizon, in radians, negative below
     * @param pressureKpa   the pressure of the air where the observer is, in kilopascals
     * @param rain          how hard it rains, from 0 to 1
     * @param floor         what is left of this kind of object in full daylight under a thick air, from 0 to 1: the one
     *                      who draws says which kind it draws
     */
    double visibility(double starElevation, double pressureKpa, double rain, double floor);

    /**
     * {@return la même chose en sachant tout de l'observateur} C'est celle-ci qui est demandée ; par défaut elle rend
     * {@link #visibility(double, double, double, double)}. Une loi qui veut l'altitude, l'heure ou les astres la
     * redéfinit.
     *
     * @param sky ce qu'on sait
     */
    default double visibility(SkyConditions sky) {
        return visibility(sky.starElevation(), sky.pressureKpa(), sky.rain(), sky.floor());
    }
}
