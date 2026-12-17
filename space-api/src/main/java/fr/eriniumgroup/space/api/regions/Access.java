package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.core.Id;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ce qui est tenté dans une région : ce que reçoivent les règles de son type. Fourni par le moteur, valable pendant
 * l'appel seulement ; des renseignements peuvent y être ajoutés.
 */
public interface Access {

    /**
     * {@return ce qui est tenté : un droit ({@code Actions.BUILD}, {@code Actions.INTERACT}) quand un joueur agit,
     * sinon une cause ({@link RegionType#EXPLOSION} et les autres, ou celle d'un mod)}
     */
    Id action();

    /** {@return le monde} */
    ServerLevel level();

    /** {@return le bloc touché, ou celui où se tient l'entité touchée} */
    BlockPos pos();

    /**
     * {@return le bloc d'où part l'effet d'un mécanisme : piston, liquide, feu, distributeur, machine} Vide pour ce que
     * fait ou porte une entité (joueur, créature, projectile, explosif amorcé) : c'est {@link #actor()}.
     */
    Optional<BlockPos> origin();

    /** {@return le bloc concerné : celui en place, ou pour une pose celui qu'on pose ; vide s'il n'y en a pas} */
    Optional<BlockState> state();

    /** {@return l'entité touchée, vide quand c'est un bloc} */
    Optional<Entity> target();

    /** {@return qui agit, vide si aucune entité n'est en cause} */
    Optional<Entity> actor();

    /** {@return qui agit, si c'est un joueur, faux joueurs compris} */
    default Optional<ServerPlayer> player() {
        return actor().filter(ServerPlayer.class::isInstance).map(ServerPlayer.class::cast);
    }
}
