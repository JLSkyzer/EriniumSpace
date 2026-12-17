package fr.eriniumgroup.space.bridge.axion;

import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Optional;
import java.util.UUID;

/** Ce qu'il est arrivé aux engins depuis la dernière fois, dit au moteur hors des écouteurs d'AxionEngine. */
public interface BodyChanges {

    /**
     * Un engin est apparu ou vient d'être relu.
     *
     * @param vessel le véhicule dont il porte la marque, vide s'il n'est pas des nôtres
     */
    void appeared(PilotableBody body, Optional<UUID> vessel);

    /**
     * Un engin est apparu à cette place, qu'il soit encore chargé ou non : un engin parti loin ou dans un autre monde
     * n'est parfois plus lisible quand on l'apprend.
     */
    void moved(UUID key, WorldPos at);

    /**
     * Un engin a quitté un monde.
     *
     * @param destroyed faux s'il n'est que déchargé ou parti dans un autre monde
     */
    void gone(UUID key, WorldPos last, boolean destroyed);
}
