package fr.eriniumgroup.space.api.event;

import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Ce que l'effacement d'une parcelle rendue va retirer, un à la fois, sur le fil du serveur. Annulé, la chose reste, et
 * la région qui reprendra la parcelle la trouvera. Un écouteur peut aussi emporter ce qu'elle contient avant qu'elle
 * disparaisse (l'inventaire d'un coffre, un animal).
 *
 * <p><b>Une chose gardée est proposée plusieurs fois</b> : un morceau se revide quand quelque chose y arrive, et une dernière
 * fois s'il est au bord de la parcelle ou sous une région ; toute la parcelle se revide quand un joueur y est passé ou qu'une
 * région cesse d'en couvrir une partie. Un écouteur qui garde un coffre et en copie le contenu ailleurs doit retenir qu'il l'a
 * fait.
 */
public abstract class CellEraseEvent extends Event {
    private final UUID region;
    private final ServerLevel level;

    CellEraseEvent(UUID region, ServerLevel level) {
        this.region = region;
        this.level = level;
    }

    /** {@return la région disparue dont c'était la parcelle} */
    public UUID region() {
        return region;
    }

    /** {@return le monde} */
    public ServerLevel level() {
        return level;
    }

    /** Un bloc qui va être retiré, avec son bloc-entité s'il en a un. */
    @Cancelable
    public static class Block extends CellEraseEvent {
        private final BlockPos pos;
        private final BlockState state;
        private final BlockEntity blockEntity;

        /**
         * Construit par le moteur.
         *
         * @param region      la région disparue
         * @param level       le monde
         * @param pos         le bloc
         * @param state       son état
         * @param blockEntity son bloc-entité, ou {@code null}
         */
        public Block(UUID region, ServerLevel level, BlockPos pos, BlockState state,
                @Nullable BlockEntity blockEntity) {
            super(region, level);
            this.pos = pos;
            this.state = state;
            this.blockEntity = blockEntity;
        }

        /** {@return le bloc} */
        public BlockPos pos() {
            return pos;
        }

        /** {@return son état} */
        public BlockState state() {
            return state;
        }

        /** {@return son bloc-entité, ou {@code null}} */
        @Nullable
        public BlockEntity blockEntity() {
            return blockEntity;
        }
    }

    /**
     * Une entité (jamais un joueur) qui va être retirée. Ce que porte un chariot ou un bateau à coffre part avec lui, sans
     * tomber ; ce qu'une entité fait naître en partant est retiré à son tour, et passe par cet événement.
     */
    @Cancelable
    public static class Creature extends CellEraseEvent {
        private final Entity entity;

        /**
         * Construit par le moteur.
         *
         * @param region la région disparue
         * @param level  le monde
         * @param entity l'entité
         */
        public Creature(UUID region, ServerLevel level, Entity entity) {
            super(region, level);
            this.entity = entity;
        }

        /** {@return l'entité} */
        public Entity entity() {
            return entity;
        }
    }
}
