package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.fml.event.IModBusEvent;

/**
 * Le moment où les mods déclarent ce qu'ils ajoutent au client, une fois au chargement. Publié sur le bus du mod, sur
 * le client seulement.
 */
public abstract class RegisterSpaceClientEvent extends Event implements IModBusEvent {

    /** Réservé au moteur. */
    protected RegisterSpaceClientEvent() {
    }

    /**
     * Déclare un voile de passage. Le serveur le désigne par son identifiant dans
     * {@code TransitRequest.effect}.
     *
     * @param effect son identifiant
     * @param veil   le voile
     * @throws IllegalStateException si l'identifiant est déjà pris
     */
    public abstract void passage(Id effect, PassageVeil veil);

    /**
     * Ajoute une règle sur les sons selon la pression (voir {@link VacuumSoundRule}). Le client demande alors la
     * pression au serveur, quel que soit son réglage.
     *
     * @param rule la règle
     */
    public abstract void vacuumSound(VacuumSoundRule rule);
}
