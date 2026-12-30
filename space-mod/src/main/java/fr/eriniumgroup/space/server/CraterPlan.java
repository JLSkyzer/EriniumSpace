package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.config.SettingPlace;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.eriniumgroup.space.api.meteors.MeteorCrater;
import fr.eriniumgroup.space.api.meteors.MeteorImpact;
import fr.eriniumgroup.space.api.meteors.ResourceSpec;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.BlockData;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.EntityData;
import fr.eriniumgroup.space.core.meteors.CraterShape;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Le cratère d'une météorite comme plan de construction : celui de la loi du moteur, et le tri qui en retire ce que la
 * protection refuse. Le plan est ensuite posé comme toute construction.
 */
final class CraterPlan {
    private static final String AIR = "minecraft:air";

    private CraterPlan() {
    }

    /**
     * Le cratère du moteur ({@code eriniumspace:crater}) : le bol, ses éjectas, les ressources au fond. Le bol est écrit
     * droit dans le plan, à partir de la profondeur de chaque colonne : un grand cratère ne tient que les deux octets par
     * place du plan.
     */
    static Optional<MeteorCrater> bowl(MeteorImpact impact) {
        ServerLevel level = impact.level();
        BlockPos struck = impact.block();
        SettingPlace here = SpaceServer.get().environment().place(level, struck);
        CraterShape shape = CraterShape.of(impact.energy(), impact.hardness(), SpaceConfig.METEOR_CRATER_SCALE.at(here),
                SpaceConfig.METEOR_CRATER_MAX_RADIUS.at(here), impact.meteor().spec().seed());
        int reach = shape.reach();
        int side = 2 * reach + 1;
        // La profondeur creusée de chaque colonne, -1 hors du bol.
        int[] dug = new int[side * side];
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                dug[(dx + reach) * side + dz + reach] = shape.depthAt(dx, dz);
            }
        }
        // Les éjectas et les ressources, peu nombreux, chacun à son écart du bloc touché.
        Map<BlockPos, String> thrown = new LinkedHashMap<>();
        ejecta(level, struck, shape, thrown);
        resources(impact.meteor().spec().resources(), dug, reach, thrown);
        return plan(struck, dug, reach, thrown);
    }

    /** Les blocs jetés : ceux du sol touché, posés à l'air au-dessus du terrain autour, au-delà du bol. */
    private static void ejecta(ServerLevel level, BlockPos struck, CraterShape shape, Map<BlockPos, String> writes) {
        BlockState ground = level.getBlockState(struck);
        if (ground.isAir() || ground.hasBlockEntity() || !ground.getFluidState().isEmpty()
                || ground.getDestroySpeed(level, struck) < 0) {
            return;
        }
        String thrown = BlockStateParser.serialize(ground);
        for (int[] at : shape.rim()) {
            int x = struck.getX() + at[0];
            int z = struck.getZ() + at[1];
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                continue;
            }
            // La première place libre au-dessus du sol, cherchée de quelques blocs au-dessus à quelques blocs en dessous.
            for (int y = struck.getY() + 3; y >= struck.getY() - 3; y--) {
                BlockPos support = new BlockPos(x, y, z);
                if (!level.getBlockState(support).canBeReplaced()) {
                    BlockPos free = support.above();
                    while (writes.containsKey(free.subtract(struck))) {
                        free = free.above();
                    }
                    if (level.getBlockState(free).canBeReplaced()) {
                        writes.put(free.subtract(struck), thrown);
                    }
                    break;
                }
            }
        }
    }

    /** Les ressources au fond du bol, du centre vers le bord, puis par-dessus. */
    private static void resources(ResourceSpec resources, int[] dug, int reach, Map<BlockPos, String> writes) {
        List<String> blocks = new ArrayList<>();
        resources.blocks().forEach(entry -> {
            for (int i = 0; i < entry.count(); i++) {
                blocks.add(entry.state());
            }
        });
        if (blocks.isEmpty()) {
            return;
        }
        int side = 2 * reach + 1;
        List<int[]> columns = new ArrayList<>();
        for (int i = 0; i < dug.length; i++) {
            if (dug[i] >= 0) {
                columns.add(new int[] {i / side - reach, i % side - reach, -dug[i]});
            }
        }
        if (columns.isEmpty()) {
            columns.add(new int[] {0, 0, 0});
        }
        columns.sort(Comparator.<int[]>comparingInt(at -> at[0] * at[0] + at[1] * at[1])
                .thenComparingInt(at -> at[0]).thenComparingInt(at -> at[1]));
        int placed = 0;
        for (int layer = 0; layer <= reach && placed < blocks.size(); layer++) {
            for (int i = 0; i < columns.size() && placed < blocks.size(); i++) {
                int[] at = columns.get(i);
                writes.put(new BlockPos(at[0], at[2] + layer, at[1]), blocks.get(placed++));
            }
        }
    }

    /** Le plan du bol et de ce qui est posé autour, à la taille de leur enveloppe ; vide s'il n'y a rien à écrire. */
    private static Optional<MeteorCrater> plan(BlockPos struck, int[] dug, int reach, Map<BlockPos, String> thrown) {
        int side = 2 * reach + 1;
        int[] low = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] high = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int i = 0; i < dug.length; i++) {
            if (dug[i] >= 0) {
                cover(low, high, i / side - reach, -dug[i], i % side - reach);
                cover(low, high, i / side - reach, dug[i], i % side - reach);
            }
        }
        thrown.keySet().forEach(at -> cover(low, high, at.getX(), at.getY(), at.getZ()));
        if (low[0] > high[0]) {
            return Optional.empty();
        }
        Blueprint.Builder builder = Blueprint.builder(high[0] - low[0] + 1, high[1] - low[1] + 1, high[2] - low[2] + 1);
        builder.dataVersion(SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        for (int i = 0; i < dug.length; i++) {
            for (int dy = -dug[i]; dy <= dug[i]; dy++) {
                builder.block(i / side - reach - low[0], dy - low[1], i % side - reach - low[2], AIR);
            }
        }
        thrown.forEach((at, state) -> builder.block(at.getX() - low[0], at.getY() - low[1], at.getZ() - low[2], state));
        return Optional.of(new MeteorCrater(builder.build(), struck.offset(low[0], low[1], low[2])));
    }

    private static void cover(int[] low, int[] high, int x, int y, int z) {
        int[] place = {x, y, z};
        for (int axis = 0; axis < 3; axis++) {
            low[axis] = Math.min(low[axis], place[axis]);
            high[axis] = Math.max(high[axis], place[axis]);
        }
    }

    /**
     * Ce qui reste d'un cratère une fois retiré ce qui ne doit pas changer.
     *
     * @param crater  le cratère trié, vide s'il n'en reste rien
     * @param refused les places que la protection refuse
     * @param busy    vrai si une place est verrouillée par une construction : à retrier plus tard
     */
    record Filtered(Optional<MeteorCrater> crater, int refused, boolean busy) {
    }

    /**
     * Retire du plan les places hors du monde, celles qui ont déjà l'état voulu, les blocs incassables, les blocs à
     * données (sauf réglage) et ce qu'une région ne laisse pas exploser, sauf les protections auxquelles le cratère passe
     * outre. Une place d'un chunk non chargé est gardée telle
     * quelle : la pose sera refusée, et réessayée.
     */
    static Filtered filter(SpaceServer space, ServerLevel level, MeteorCrater crater) {
        Blueprint plan = crater.plan();
        BlockPos origin = crater.origin();
        Id dimension = Convert.dimension(level);
        Set<MeteorCrater.Protection> ignores = crater.ignores();
        boolean destroyData = ignores.contains(MeteorCrater.Protection.BLOCK_ENTITIES)
                || SpaceConfig.METEOR_DESTROY_BLOCK_ENTITIES.at(space.environment().place(level, origin));
        boolean breakAll = ignores.contains(MeteorCrater.Protection.UNBREAKABLE);
        boolean anywhere = ignores.contains(MeteorCrater.Protection.REGIONS);
        List<String> palette = plan.palette();
        BlockState[] wanted = new BlockState[palette.size()];
        for (int i = 1; i < wanted.length; i++) {
            try {
                wanted[i] = BlockStateParser.parseForBlock(level.holderLookup(Registries.BLOCK), palette.get(i), false)
                        .blockState();
            } catch (CommandSyntaxException | RuntimeException e) {
                // Un bloc que ce serveur ne connaît pas : la pose le dira.
                wanted[i] = null;
            }
        }
        short[] cells = plan.blocks();
        // Ce qui reste du plan, et le nombre de places qu'il écrit.
        short[] left = new short[cells.length];
        int kept = 0;
        int refused = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = 0; y < plan.sizeY(); y++) {
            for (int z = 0; z < plan.sizeZ(); z++) {
                for (int x = 0; x < plan.sizeX(); x++) {
                    int index = plan.index(x, y, z);
                    int entry = cells[index] & 0xFFFF;
                    if (entry == 0) {
                        continue;
                    }
                    at.set(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
                    if (level.isOutsideBuildHeight(at)) {
                        continue;
                    }
                    if (space.structureLocks().locked(dimension, at.getX(), at.getY(), at.getZ())) {
                        return new Filtered(Optional.of(crater), refused, true);
                    }
                    if (level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) != null) {
                        BlockState current = level.getBlockState(at);
                        if (current == wanted[entry]) {
                            continue;
                        }
                        if (!breakAll && current.getDestroySpeed(level, at) < 0 || !destroyData && current.hasBlockEntity()
                                || !anywhere && !RegionProtection.mayChange(level, at, RegionType.EXPLOSION, null, null)) {
                            refused++;
                            continue;
                        }
                    }
                    left[index] = cells[index];
                    kept++;
                }
            }
        }
        List<EntityData> entities = new ArrayList<>();
        for (EntityData entity : plan.entities()) {
            BlockPos place = BlockPos.containing(origin.getX() + entity.x(), origin.getY() + entity.y(),
                    origin.getZ() + entity.z());
            if (anywhere || level.getChunkSource().getChunkNow(place.getX() >> 4, place.getZ() >> 4) == null
                    || RegionProtection.mayChange(level, place, RegionType.EXPLOSION, null, null)) {
                entities.add(entity);
            } else {
                refused++;
            }
        }
        return new Filtered(trimmed(crater, left, kept > 0, entities, level.getMinBuildHeight(), level.getMaxBuildHeight()),
                refused, false);
    }

    /**
     * Le même plan réduit à ces places, avec leurs données de blocs, et à ces entités, et coupé aux hauteurs du monde : une
     * pose dont la boîte dépasse le monde est refusée entière, même si rien de ce qu'elle écrit n'en sort.
     */
    private static Optional<MeteorCrater> trimmed(MeteorCrater crater, short[] left, boolean writes,
            List<EntityData> entities, int floor, int ceiling) {
        Blueprint plan = crater.plan();
        if (!writes && entities.isEmpty()) {
            return Optional.empty();
        }
        // Les couches du plan qui sont dans le monde ; une couche se suit d'un seul tenant dans les places.
        int from = Math.max(0, floor - crater.origin().getY());
        int to = Math.min(plan.sizeY(), ceiling - crater.origin().getY());
        if (to <= from) {
            return Optional.empty();
        }
        int layer = plan.sizeX() * plan.sizeZ();
        Map<String, int[]> anchors = new LinkedHashMap<>();
        plan.anchors().forEach((name, at) -> {
            if (at[1] >= from && at[1] < to) {
                anchors.put(name, new int[] {at[0], at[1] - from, at[2]});
            }
        });
        return Optional.of(new MeteorCrater(new Blueprint(plan.sizeX(), to - from, plan.sizeZ(), plan.palette(),
                Arrays.copyOfRange(left, from * layer, to * layer),
                plan.blockData().stream().filter(data -> left[data.index()] != 0)
                        .map(data -> new BlockData(data.index() - from * layer, data.nbt())).toList(),
                entities.stream().filter(entity -> entity.y() >= from && entity.y() < to)
                        .map(entity -> new EntityData(entity.x(), entity.y() - from, entity.z(), entity.nbt())).toList(),
                anchors, plan.dataVersion(), plan.meta()), crater.origin().above(from), crater.ignores()));
    }
}
