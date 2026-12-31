package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;

/**
 * Pour quels engins en vol le moteur fait charger la course devant eux ({@link PilotableBody#loadAhead}) : un engin
 * chargé ainsi attend, sans perdre sa vitesse, un chunk qui n'est pas prêt, et reste simulé loin de tout joueur. Déclarée
 * par {@code RegisterSpaceEvent.trajectoryLoadingRule}. Les règles se suivent dans l'ordre où elles sont déclarées :
 * chacune reçoit ce qu'a dit la précédente, la première ce que dit le réglage {@code flight.trajectoryLoading}, et la
 * dernière décide.
 *
 * <p>Demandée sur le fil du serveur, à chaque tick, pour chaque engin qui vole dans une zone de vol et que le moteur
 * n'immobilise pas ({@link VesselType#holdWhenUnattended}). Une réponse qui change (un pilote automatique gardé dans
 * {@link Vessel#data()}) prend effet au tick même ; une règle qui échoue laisse la réponse précédente. Le coût est du
 * chargement de chunks : l'engin en fait charger sur sa route aussi longtemps qu'il vole, avec ou sans joueur près de lui.
 */
public interface TrajectoryLoadingRule {

    /** {@return son identifiant} */
    Id id();

    /**
     * {@return vrai pour faire charger la course de cet engin} Rendre {@code wanted} pour les engins qui ne sont pas les
     * siens.
     *
     * @param vessel l'engin
     * @param wanted ce que disent le réglage et les règles d'avant
     */
    boolean loads(Vessel vessel, boolean wanted);
}
