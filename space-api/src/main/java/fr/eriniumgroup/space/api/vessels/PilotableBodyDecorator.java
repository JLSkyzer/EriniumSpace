package fr.eriniumgroup.space.api.vessels;

/**
 * Complète le corps pilotable d'un véhicule, celui du moteur (AxionEngine) comme celui d'un autre mod : rendre un
 * {@link ForwardingPilotableBody} qui redéfinit ce qu'on change. Déclaré par
 * {@code RegisterSpaceEvent.pilotableBodyDecorator} ; les décorateurs s'appliquent dans l'ordre des déclarations, à
 * chaque fois qu'un corps est pris (création, relecture, changement de monde), sur le fil du serveur.
 */
@FunctionalInterface
public interface PilotableBodyDecorator {

    /**
     * {@return le corps à utiliser : {@code body} lui-même, ou un habillage de {@code body}} Une erreur ou {@code null}
     * laisse {@code body}.
     *
     * @param vessel le véhicule
     * @param body   son corps
     */
    PilotableBody decorate(Vessel vessel, PilotableBody body);
}
