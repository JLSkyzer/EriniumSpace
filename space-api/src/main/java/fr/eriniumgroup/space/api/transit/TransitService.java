package fr.eriniumgroup.space.api.transit;

import fr.eriniumgroup.space.core.Id;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * Les passages d'un monde à un autre : le terrain d'arrivée est chargé d'avance, un voile couvre le changement chez les
 * joueurs, et le départ n'a lieu qu'une fois tout prêt.
 */
public interface TransitService {

    /**
     * {@return ceux qui ont été emmenés, une fois le passage fait ; liste vide s'il est abandonné} Se complète sur le
     * fil du serveur. Le passage est abandonné si la première entité ne peut plus partir ou si le terrain ne se charge
     * pas ; une autre entité qui ne le peut plus est seulement laissée.
     *
     * @param who        les entités, d'un même monde, la première menant le passage
     * @param to         le monde d'arrivée
     * @param at         l'endroit d'arrivée, dont le terrain est chargé
     * @param stillValid revérifié pour chacune jusqu'au départ
     * @param move       le déplacement lui-même, appelé avec ceux qui partent quand tout est prêt
     * @param effect     le voile à montrer aux joueurs, {@code null} pour celui par défaut
     * @param effectData ce que ce voile reçoit
     * @throws IllegalArgumentException si la liste est vide ou les entités de mondes différents
     * @throws IllegalStateException    si l'une d'elles est déjà en passage
     */
    CompletionStage<List<Entity>> move(Collection<Entity> who, ServerLevel to, BlockPos at,
            Predicate<Entity> stillValid, Consumer<List<Entity>> move, @Nullable Id effect, CompoundTag effectData);

    /**
     * {@return {@code true} si cette entité est en passage}
     *
     * @param entity son UUID
     */
    boolean pending(UUID entity);
}
