package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.eriniumgroup.space.core.Notice;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.regions.RegionImpl;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RestoreReport;
import fr.eriniumgroup.space.core.mirror.BlockMirror;
import fr.eriniumgroup.space.core.mirror.MirrorCell;
import fr.eriniumgroup.space.core.mirror.Silhouette;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * La miniature des régions dont le type est {@code mirrored} : la forme grossière de leurs blocs, relevée quand le jeu
 * enregistre un chunk et envoyée à qui voit la région. Elle suit donc les constructions avec le retard des
 * sauvegardes.
 */
final class RegionMirrors {
    private final SpaceServer space;
    private final BlockMirror mirror;
    private final Executor background;
    private final Registrations types = EriniumSpace.registrations();
    private final Map<UUID, byte[]> miniatures = new ConcurrentHashMap<>();
    private final Set<UUID> stale = ConcurrentHashMap.newKeySet();

    RegionMirrors(SpaceServer space, Executor background) {
        this.space = space;
        this.mirror = space.simulation().mirror();
        this.background = background;
        space.regions().records().stream().filter(this::mirrored).forEach(region -> stale.add(region.id()));
    }

    private boolean mirrored(RegionImpl region) {
        RegionType type = types.regionTypes.get(region.type()).orElse(null);
        return type != null && ModCalls.allows("mirroring of " + region.type(), type::mirrored);
    }

    Optional<byte[]> miniature(UUID region) {
        return Optional.ofNullable(miniatures.get(region)).map(byte[]::clone);
    }

    /** Recopie ce que ce chunk a des régions concernées ; l'écriture se fait hors du fil du serveur. */
    void capture(ServerLevel level, LevelChunk chunk) {
        ChunkPos column = chunk.getPos();
        Box area = new Box(column.getMinBlockX(), level.getMinBuildHeight(), column.getMinBlockZ(),
                column.getMaxBlockX(), level.getMaxBuildHeight() - 1, column.getMaxBlockZ());
        for (RegionImpl region : space.regions().overlapping(Convert.dimension(level), List.of(area))) {
            if (!mirrored(region)) {
                continue;
            }
            Map<BlockMirror.CellPos, MirrorCell> cells = cells(level, chunk, region.boxes());
            UUID id = region.id();
            background.execute(() -> SpaceServer.guard("mirror of region " + id, () -> {
                mirror.save(id, cells);
                stale.add(id);
            }));
        }
    }

    private static Map<BlockMirror.CellPos, MirrorCell> cells(ServerLevel level, LevelChunk chunk,
            List<Box> boxes) {
        Map<BlockMirror.CellPos, MirrorCell> cells = new LinkedHashMap<>();
        ChunkPos column = chunk.getPos();
        for (int index = 0; index < chunk.getSectionsCount(); index++) {
            int sectionY = level.getSectionYFromSectionIndex(index);
            LevelChunkSection section = chunk.getSection(index);
            List<String> palette = new ArrayList<>(List.of(MirrorCell.AIR));
            Map<BlockState, Short> known = new LinkedHashMap<>();
            short[] blocks = new short[MirrorCell.VOLUME];
            Map<Integer, byte[]> data = new LinkedHashMap<>();
            if (!section.hasOnlyAir()) {
                for (int at = 0; at < MirrorCell.VOLUME; at++) {
                    int x = at & 15;
                    int y = at >> 8;
                    int z = at >> 4 & 15;
                    BlockState state = section.getBlockState(x, y, z);
                    if (state.isAir() || boxes.stream().noneMatch(box -> box.contains(column.getMinBlockX() + x,
                            (sectionY << 4) + y, column.getMinBlockZ() + z))) {
                        continue;
                    }
                    blocks[MirrorCell.index(x, y, z)] = known.computeIfAbsent(state, s -> {
                        palette.add(BlockStateParser.serialize(s));
                        return (short) (palette.size() - 1);
                    });
                    if (state.hasBlockEntity()) {
                        BlockEntity entity = chunk.getBlockEntity(new BlockPos(column.getMinBlockX() + x,
                                (sectionY << 4) + y, column.getMinBlockZ() + z));
                        if (entity != null) {
                            data.put(MirrorCell.index(x, y, z), write(entity.saveWithFullMetadata()));
                        }
                    }
                }
            }
            // Les sections vides comptent : elles effacent ce qui a été démoli.
            cells.put(new BlockMirror.CellPos(column.x, sectionY, column.z),
                    new MirrorCell(palette, blocks, data));
        }
        return cells;
    }

    /** Refait les miniatures dont les blocs ont été relevés depuis la dernière fois. */
    void refresh() {
        for (UUID id : List.copyOf(stale)) {
            stale.remove(id);
            space.regions().records().stream().filter(region -> region.id().equals(id)).findFirst()
                    .ifPresent(region -> {
                        Box first = region.boxes().get(0);
                        RegionType type = types.regionTypes.get(region.type()).orElse(null);
                        int asked = type == null ? 2000 : ModCalls.ask("miniature of " + region.type(), 2000,
                                () -> type.miniatureCubes(RegionServiceImpl.view(region)));
                        int size = type == null ? 4 : ModCalls.ask("miniature of " + region.type(), 4,
                                () -> type.miniatureCubeSize(RegionServiceImpl.view(region)));
                        int cubes = Math.max(1, asked);
                        background.execute(() -> SpaceServer.guard("miniature of region " + id, () -> shape(id, cubes, size,
                                (first.minX() + first.maxX()) >> 1, (first.minY() + first.maxY()) >> 1,
                                (first.minZ() + first.maxZ()) >> 1)));
                    });
        }
    }

    private void shape(UUID id, int limit, int size, int x, int y, int z) {
        List<Notice> problems = new ArrayList<>();
        Map<BlockMirror.CellPos, MirrorCell> cells = mirror.load(id, problems);
        problems.forEach(problem -> EriniumSpace.LOGGER.warn("{}", problem));
        if (!cells.isEmpty()) {
            miniatures.put(id, Silhouette.of(cells, x, y, z, limit, size));
        }
    }

    /** Repose ce qui manque à la région d'après sa copie, courante ou d'une sauvegarde. */
    RestoreReport restore(ServerLevel level, Region region, RegionType type, BlockMirror source) {
        List<Notice> problems = new ArrayList<>();
        Map<BlockMirror.CellPos, MirrorCell> cells = source.load(region.id(), problems);
        RestoreReport done = restore(level, cells, region, type);
        problems.addAll(done.problems());
        return new RestoreReport(done.placed(), done.kept(), problems);
    }

    BlockMirror current() {
        return mirror;
    }

    private static BlockPos position(BlockMirror.CellPos cell, int at) {
        return new BlockPos((cell.x() << 4) + (at & 15), (cell.y() << 4) + (at >> 8),
                (cell.z() << 4) + (at >> 4 & 15));
    }

    /**
     * Repose les blocs manquants et les états perdus. Un autre bloc posé à la place est laissé, et rien n'est
     * retiré. Rien de ce qu'un bloc contient n'est rendu : ce serait dupliqué.
     */
    private static RestoreReport restore(ServerLevel level, Map<BlockMirror.CellPos, MirrorCell> cells,
            Region region, RegionType type) {
        int placed = 0;
        int kept = 0;
        List<Notice> problems = new ArrayList<>();
        var lookup = level.holderLookup(Registries.BLOCK);
        for (Map.Entry<BlockMirror.CellPos, MirrorCell> entry : cells.entrySet()) {
            BlockMirror.CellPos cell = entry.getKey();
            BlockState[] states = new BlockState[entry.getValue().palette().size()];
            for (int i = 0; i < states.length; i++) {
                String text = entry.getValue().palette().get(i);
                try {
                    states[i] = BlockStateParser.parseForBlock(lookup, text, false).blockState();
                } catch (CommandSyntaxException e) {
                    problems.add(Notice.of("data.mirror_block", "unknown block %1$s", text));
                }
            }
            for (int at = 0; at < MirrorCell.VOLUME; at++) {
                BlockState wanted = states[entry.getValue().blocks()[at]];
                if (wanted == null || wanted.isAir() || !region.contains(position(cell, at))) {
                    continue;
                }
                BlockPos pos = position(cell, at);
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
                BlockState placing = wanted;
                BlockGuard.trusted(() -> level.setBlock(pos, placing, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
                placed++;
                byte[] data = entry.getValue().data().get(at);
                BlockEntity entity = level.getBlockEntity(pos);
                if (!sameBlock && data != null && entity != null) {
                    CompoundTag saved = read(data);
                    entity.load(ModCalls.ask("restored block data of " + region.type(), new CompoundTag(),
                            () -> type.restoredBlockData(region, entity, saved.copy())));
                    entity.setChanged();
                }
            }
        }
        EriniumSpace.LOGGER.info("Restore of region {}: {} blocks placed, {} left as they are", region.id(), placed,
                kept);
        return new RestoreReport(placed, kept, problems);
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
    /** La région disparaît. */
    void delete(UUID region) {
        stale.remove(region);
        background.execute(() -> SpaceServer.guard("mirror of region " + region, () -> {
            mirror.delete(region);
            miniatures.remove(region);
        }));
    }
}
