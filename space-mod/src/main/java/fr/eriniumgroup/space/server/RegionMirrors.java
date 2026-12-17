package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.regions.RegionImpl;
import fr.eriniumgroup.space.core.stations.MirrorCell;
import fr.eriniumgroup.space.core.stations.Silhouette;
import fr.eriniumgroup.space.core.stations.StationMirror;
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
    private static final int MAX_CUBES = 2000;

    private final SpaceServer space;
    private final StationMirror mirror;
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
            Map<StationMirror.CellPos, MirrorCell> cells = cells(level, chunk, region.boxes());
            UUID id = region.id();
            background.execute(() -> SpaceServer.guard("mirror of region " + id, () -> {
                mirror.save(id, cells);
                stale.add(id);
            }));
        }
    }

    private static Map<StationMirror.CellPos, MirrorCell> cells(ServerLevel level, LevelChunk chunk,
            List<Box> boxes) {
        Map<StationMirror.CellPos, MirrorCell> cells = new LinkedHashMap<>();
        ChunkPos column = chunk.getPos();
        for (int index = 0; index < chunk.getSectionsCount(); index++) {
            int sectionY = level.getSectionYFromSectionIndex(index);
            LevelChunkSection section = chunk.getSection(index);
            List<String> palette = new ArrayList<>(List.of(MirrorCell.AIR));
            Map<BlockState, Short> known = new LinkedHashMap<>();
            short[] blocks = new short[MirrorCell.VOLUME];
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
                }
            }
            // Les sections vides comptent : elles effacent ce qui a été démoli.
            cells.put(new StationMirror.CellPos(column.x, sectionY, column.z),
                    new MirrorCell(palette, blocks, Map.of()));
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
                        background.execute(() -> SpaceServer.guard("miniature of region " + id, () -> shape(id,
                                (first.minX() + first.maxX()) >> 1, (first.minY() + first.maxY()) >> 1,
                                (first.minZ() + first.maxZ()) >> 1)));
                    });
        }
    }

    private void shape(UUID id, int x, int y, int z) {
        List<String> problems = new ArrayList<>();
        Map<StationMirror.CellPos, MirrorCell> cells = mirror.load(id, problems);
        problems.forEach(problem -> EriniumSpace.LOGGER.warn("{}", problem));
        if (!cells.isEmpty()) {
            miniatures.put(id, Silhouette.of(cells, x, y, z, MAX_CUBES));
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
