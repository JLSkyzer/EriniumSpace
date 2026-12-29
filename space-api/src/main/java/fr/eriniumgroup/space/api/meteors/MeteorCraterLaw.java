package fr.eriniumgroup.space.api.meteors;

import java.util.Optional;

/**
 * La loi d'un cratère, déclarée par {@code RegisterSpaceEvent.meteorCrater} et choisie par {@link MeteorSpec#crater}.
 * Appelée au choc, sur le fil du serveur.
 *
 * <p>La loi rend un plan quelconque : blocs, air (qui creuse), places vides ({@code Blueprint.VOID}, laissées),
 * données de blocs, entités. Le moteur le pose comme toute construction (étalée, journalisée, annulable) <b>après en
 * avoir retiré ce que la protection refuse</b>, sauf les protections que le cratère dit passer outre
 * ({@link MeteorCrater#ignores}). Une loi qui lève ne fait pas de cratère ; dit une fois au journal.
 */
@FunctionalInterface
public interface MeteorCraterLaw {

    /**
     * {@return le cratère de ce choc ; vide pour aucun}
     *
     * @param impact le choc
     */
    Optional<MeteorCrater> crater(MeteorImpact impact);
}
