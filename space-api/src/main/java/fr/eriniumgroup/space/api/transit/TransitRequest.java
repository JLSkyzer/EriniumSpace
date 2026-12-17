package fr.eriniumgroup.space.api.transit;

import fr.eriniumgroup.space.core.Id;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;

/** Un passage à lancer. Donner ses {@link #passengers}, puis {@link #start}. Ne sert qu'une fois. */
public interface TransitRequest {

    /**
     * {@return cette demande, avec ces entités ajoutées} Toutes d'un même monde ; la première ajoutée mène le passage.
     *
     * @param who les entités
     */
    TransitRequest passengers(Collection<? extends Entity> who);

    /**
     * {@return cette demande}
     *
     * @param stillValid revérifié pour chaque entité jusqu'au départ ; par défaut, qu'elle soit vivante
     */
    TransitRequest validIf(Predicate<Entity> stillValid);

    /**
     * {@return cette demande}
     *
     * @param move le déplacement lui-même, appelé avec ceux qui partent quand tout est prêt ; par défaut le moteur les
     *             téléporte à l'arrivée sans les tourner
     */
    TransitRequest mover(Consumer<List<Entity>> move);

    /**
     * {@return cette demande}
     *
     * @param effect le voile à montrer aux joueurs, {@code null} pour celui par défaut, qui est le défaut
     * @param data   ce que ce voile reçoit
     */
    TransitRequest effect(@Nullable Id effect, CompoundTag data);

    /**
     * {@return cette demande}
     *
     * @param chunkRadius le rayon en chunks autour de l'arrivée qui doit être chargé avant le départ ; par défaut un
     * @throws IllegalArgumentException s'il est négatif
     */
    TransitRequest preload(int chunkRadius);

    /**
     * {@return ceux qui ont été emmenés, une fois le passage fait ; liste vide s'il est abandonné} Se complète sur le fil
     * du serveur. Le passage est abandonné si la première entité ne peut plus partir ou si le terrain ne se charge pas ;
     * une autre entité qui ne le peut plus est seulement laissée.
     *
     * @throws IllegalArgumentException si les entités sont de mondes différents ou si le voile est inconnu
     * @throws IllegalStateException    s'il n'y a pas de passager ou si l'un d'eux est déjà en passage
     */
    CompletionStage<List<Entity>> start();
}
