package fr.eriniumgroup.space.bridge.axion;

import fr.eriniumgroup.space.api.vessels.BodySeat;
import java.util.Collection;
import java.util.UUID;
import net.minecraft.world.entity.Entity;

/**
 * Ce que le moteur décide des sièges des engins, au moment où AxionEngine le demande. Un engin qui n'est le corps
 * d'aucun véhicule est laissé à lui-même : on accepte tout.
 *
 * <p>Les clés rendues sont des clés de traduction, que le mod traduit.
 */
public interface SeatRules {

    /** {@return {@code null} si cette entité peut s'asseoir, sinon la clé de la raison} */
    String mayEnter(UUID body, BodySeat seat, Entity passenger);

    /** {@return {@code null} si cette entité peut descendre d'elle-même, sinon la clé de la raison} */
    String mayExit(UUID body, BodySeat seat, Entity passenger);

    /** {@return {@code false} si elle n'a rien à faire là et doit être relevée} */
    boolean entered(UUID body, BodySeat seat, Entity passenger);

    /** Elle vient de quitter son siège, l'engin restant là : ni déchargement, ni changement de monde de l'engin. */
    void exited(UUID body, BodySeat seat, Entity passenger);

    /** Un engin va être déplacé avec ceux-là : ils ne sortent de rien d'eux-mêmes. */
    void carriedAway(Collection<? extends Entity> entities);
}
