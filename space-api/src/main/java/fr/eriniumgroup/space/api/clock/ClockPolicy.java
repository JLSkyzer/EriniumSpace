package fr.eriniumgroup.space.api.clock;

import fr.eriniumgroup.space.core.Id;

/**
 * Ce qu'il advient de l'heure de l'univers pendant que le serveur est arrêté. La configuration choisit la règle.
 */
public interface ClockPolicy {

    /** {@return son identifiant, à écrire dans la configuration} */
    Id id();

    /**
     * {@return les secondes d'univers à ajouter au redémarrage ; zéro pour reprendre où l'on en était} Une valeur
     * négative ou indéfinie vaut zéro.
     *
     * @param stoppedRealSeconds la durée réelle de l'arrêt
     * @param rate               les secondes d'univers par seconde réelle
     */
    double catchUp(double stoppedRealSeconds, double rate);
}
