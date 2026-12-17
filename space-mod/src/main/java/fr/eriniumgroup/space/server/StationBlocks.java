package fr.eriniumgroup.space.server;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.stations.MirrorCell;
import fr.eriniumgroup.space.core.stations.Parcels;
import fr.eriniumgroup.space.core.stations.Station;
import fr.eriniumgroup.space.core.stations.StationMirror;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Passe des blocs du jeu à leur copie, et retour. */
final class StationBlocks {

    record Restored(int placed, int kept, List<String> problems) {
    }

    private StationBlocks() {
    }

    /** Les cellules d'une colonne de chunk comprises dans la hauteur d'une parcelle, vides comprises. */
    static Map<StationMirror.CellPos, MirrorCell> capture(ServerLevel level, LevelChunk chunk, Station station) {
        Map<StationMirror.CellPos, MirrorCell> cells = new LinkedHashMap<>();
        ChunkPos column = chunk.getPos();
        for (int sectionY = Parcels.MIN_Y >> 4; sectionY < (Parcels.MIN_Y + Parcels.HEIGHT) >> 4; sectionY++) {
            LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(sectionY));
            List<String> palette = new ArrayList<>(List.of(MirrorCell.AIR));
            Map<BlockState, Short> known = new HashMap<>();
            short[] blocks = new short[MirrorCell.VOLUME];
            Map<Integer, byte[]> data = new LinkedHashMap<>();
            if (!section.hasOnlyAir()) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            BlockState state = section.getBlockState(x, y, z);
                            if (state.isAir()) {
                                continue;
                            }
                            int at = MirrorCell.index(x, y, z);
                            blocks[at] = known.computeIfAbsent(state, s -> {
                                palette.add(BlockStateParser.serialize(s));
                                return (short) (palette.size() - 1);
                            });
                            if (state.hasBlockEntity()) {
                                BlockEntity entity = chunk.getBlockEntity(new BlockPos(column.getMinBlockX() + x,
                                        (sectionY << 4) + y, column.getMinBlockZ() + z));
                                if (entity != null) {
                                    data.put(at, write(entity.saveWithFullMetadata()));
                                }
                            }
                        }
                    }
                }
            }
            cells.put(new StationMirror.CellPos(column.x, sectionY, column.z),
                    new MirrorCell(palette, blocks, data));
        }
        return cells;
    }

    /**
     * Repose les blocs manquants et les états perdus. Un autre bloc posé à la place est laissé, et rien n'est
     * retiré. Les piles d'objets ne sont pas rendues : elles seraient dupliquées.
     */
    static Restored restore(ServerLevel level, Map<StationMirror.CellPos, MirrorCell> cells) {
        int placed = 0;
        int kept = 0;
        List<String> problems = new ArrayList<>();
        var lookup = level.holderLookup(Registries.BLOCK);
        for (Map.Entry<StationMirror.CellPos, MirrorCell> entry : cells.entrySet()) {
            StationMirror.CellPos cell = entry.getKey();
            BlockState[] states = new BlockState[entry.getValue().palette().size()];
            for (int i = 0; i < states.length; i++) {
                String text = entry.getValue().palette().get(i);
                try {
                    states[i] = BlockStateParser.parseForBlock(lookup, text, false).blockState();
                } catch (CommandSyntaxException e) {
                    problems.add("unknown block " + text);
                }
            }
            for (int at = 0; at < MirrorCell.VOLUME; at++) {
                BlockState wanted = states[entry.getValue().blocks()[at]];
                if (wanted == null || wanted.isAir()) {
                    continue;
                }
                BlockPos pos = new BlockPos((cell.x() << 4) + (at & 15), (cell.y() << 4) + (at >> 8),
                        (cell.z() << 4) + (at >> 4 & 15));
                BlockState present = level.getBlockState(pos);
                if (present == wanted) {
                    continue;
                }
                boolean sameBlock = present.is(wanted.getBlock());
                if (!sameBlock && !present.canBeReplaced()) {
                    kept++;
                    continue;
                }
                // Sans mise à jour des voisins : une torche ou un fil reposé avant son support ne tombe pas.
                level.setBlock(pos, wanted, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                placed++;
                byte[] data = entry.getValue().data().get(at);
                BlockEntity entity = level.getBlockEntity(pos);
                if (!sameBlock && data != null && entity != null) {
                    CompoundTag tag = read(data);
                    stripItems(tag);
                    entity.load(tag);
                    entity.setChanged();
                }
            }
        }
        EriniumSpace.LOGGER.info("Station restore: {} blocks placed, {} left as they are", placed, kept);
        return new Restored(placed, kept, problems);
    }

    /** Retire, à toute profondeur, ce qui ressemble à une pile d'objets ({@code id} et {@code Count}). */
    static void stripItems(CompoundTag tag) {
        for (String key : List.copyOf(tag.getAllKeys())) {
            Tag value = tag.get(key);
            if (value instanceof CompoundTag child) {
                if (isStack(child)) {
                    tag.remove(key);
                } else {
                    stripItems(child);
                }
            } else if (value instanceof ListTag list) {
                strip(list);
            }
        }
    }

    private static void strip(ListTag list) {
        for (int i = list.size() - 1; i >= 0; i--) {
            Tag value = list.get(i);
            if (value instanceof CompoundTag child) {
                if (isStack(child)) {
                    list.remove(i);
                } else {
                    stripItems(child);
                }
            } else if (value instanceof ListTag inner) {
                strip(inner);
            }
        }
    }

    private static boolean isStack(CompoundTag tag) {
        return tag.contains("id", Tag.TAG_STRING) && tag.contains("Count");
    }

    private static byte[] write(CompoundTag tag) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            NbtIo.write(tag, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static CompoundTag read(byte[] bytes) {
        try {
            return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
