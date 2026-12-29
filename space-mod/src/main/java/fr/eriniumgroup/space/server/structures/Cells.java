package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.server.BlockGuard;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Lire et écrire une place du monde comme le font la pose, le déplacement et le retour arrière : sans mise à jour des
 * voisins (une torche reposée avant son support ne tombe pas), sans rien lâcher au sol (le contenu d'un bloc écrasé vit dans
 * le journal), données du bloc comprises. Fil du serveur.
 */
final class Cells {
    /** Envoyer aux joueurs, sans réaction des voisins ni mise à jour de forme. */
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private Cells() {
    }

    /** Les données de ce bloc comme un plan les garde : avec leur type, sans leur place ; {@code null} s'il n'en a pas. */
    @Nullable
    static byte[] dataOf(ServerLevel level, BlockPos pos, BlockState state) {
        if (!state.hasBlockEntity()) {
            return null;
        }
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) {
            return null;
        }
        CompoundTag tag = entity.saveWithId();
        tag.remove("x");
        tag.remove("y");
        tag.remove("z");
        return Nbts.bytes(tag);
    }

    /**
     * Pose cet état et ces données à cette place.
     *
     * @param data les données du bloc, ou {@code null}
     */
    static void put(ServerLevel level, BlockPos pos, BlockState state, @Nullable byte[] data) {
        BlockState old = level.getBlockState(pos);
        if (old != state) {
            // Le contenu d'un coffre qu'on remplace est au journal : le bloc ne le lâche pas en disparaissant.
            if (old.hasBlockEntity() && !old.is(state.getBlock()) && level.getBlockEntity(pos) != null) {
                level.removeBlockEntity(pos);
            }
            BlockGuard.trusted(() -> level.setBlock(pos, state, FLAGS));
        }
        if (data != null && state.hasBlockEntity()) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity == null) {
                entity = level.getChunkAt(pos).getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE);
            }
            if (entity != null) {
                entity.load(Nbts.tag(data));
                entity.setChanged();
                level.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL);
            }
        }
    }

    /** Les états d'une palette, lus une fois : {@code null} pour ce que ce serveur ne connaît pas. */
    static final class Parser {
        private final HolderLookup<Block> blocks;
        private final Map<String, BlockState> known = new HashMap<>();

        Parser(ServerLevel level) {
            this.blocks = level.holderLookup(Registries.BLOCK);
        }

        @Nullable
        BlockState parse(String text) {
            if (known.containsKey(text)) {
                return known.get(text);
            }
            BlockState state;
            try {
                state = BlockStateParser.parseForBlock(blocks, text, false).blockState();
            } catch (CommandSyntaxException | RuntimeException e) {
                state = null;
            }
            known.put(text, state);
            return state;
        }
    }

    /** L'air que le jeu met à la place d'un bloc effacé. */
    static BlockState air() {
        return Blocks.AIR.defaultBlockState();
    }
}
