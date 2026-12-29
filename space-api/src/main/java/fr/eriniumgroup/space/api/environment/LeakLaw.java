package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.environment.EnvironmentQuery;

/**
 * Comment l'air d'un volume étanche percé rejoint celui du lieu. Déclarée par {@code RegisterSpaceEvent.leakLaw} et
 * choisie par {@code environment.laws.leak}. Celle du moteur, {@code eriniumspace:linear}, avance de
 * {@code environment.volume.leakPerSecond} kPa par seconde.
 *
 * <p>Appelée souvent, sur le fil du serveur : rapide, sans effet de bord.
 */
public interface LeakLaw {

    /**
     * Un volume percé.
     *
     * @param query     le point
     * @param inside    la pression du volume avant la fuite, en kPa
     * @param outside   la pression du lieu, en kPa
     * @param seconds   les secondes de jeu depuis le percement
     * @param perSecond {@code environment.volume.leakPerSecond} à ce point
     */
    record Leak(EnvironmentQuery query, double inside, double outside, double seconds, double perSecond) {
    }

    /**
     * {@return la pression au point, en kPa} Rendre {@code outside} : l'air du volume est parti. Une loi qui lève ou rend
     * {@code NaN} est remplacée par celle du moteur.
     *
     * @param leak le volume percé
     */
    double pressure(Leak leak);
}
