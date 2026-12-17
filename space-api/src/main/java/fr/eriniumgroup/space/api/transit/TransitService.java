package fr.eriniumgroup.space.api.transit;

import fr.eriniumgroup.space.core.Id;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Les passages d'un monde à un autre : le terrain d'arrivée est chargé d'avance, un voile couvre le changement chez les
 * joueurs, et le départ n'a lieu qu'une fois tout prêt.
 */
public interface TransitService {

    /**
     * Le nom de l'effet que le moteur annonce quand un véhicule traverse l'atmosphère d'un astre avec des joueurs : un
     * mod y branche son voile. Ses données : {@code exit}, vrai en repartant vers l'espace, et {@code body},
     * l'identifiant de l'astre.
     */
    Id ATMOSPHERE = new Id("eriniumspace", "atmosphere");

    /**
     * {@return une demande de passage, à compléter}
     *
     * @param to le monde d'arrivée
     * @param at l'endroit d'arrivée, pris tel quel
     */
    TransitRequest request(ServerLevel to, BlockPos at);

    /**
     * {@return {@code true} si cette entité est en passage}
     *
     * @param entity son UUID
     */
    boolean pending(UUID entity);
}
