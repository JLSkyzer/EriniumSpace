package fr.eriniumgroup.space.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.AirtightRule;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.environment.RefillRule;
import fr.eriniumgroup.space.api.environment.Volume;
import fr.eriniumgroup.space.api.environment.VolumeEvent;
import fr.eriniumgroup.space.api.environment.VolumeService;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.environment.VolumeScan;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.zones.ZoneRecord;
import fr.eriniumgroup.space.server.environment.ZoneLayer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;

/**
 * Les volumes étanches. Un volume pressurisé est une zone de conditions propres en blocs, dont les données portent son
 * état ({@code volume} : le bloc de sa place, percé ou non, depuis quand) : tout est sauvegardé avec les zones, et un lot
 * abandonné les défait ensemble. Ne restent en mémoire que les horaires des recontrôles.
 */
final class VolumeServiceImpl implements VolumeService {
    static final String STATE = "volume";
    /** Le pas des volumes qui se remplissent. */
    private static final int REFILL_TICKS = 20;

    /** Un volume suivi, relu quand son enregistrement change. */
    private static final class Tracked {
        private ZoneRecord record;
        private Id dimension;
        private BlockPos origin;
        private BlockPos min;
        private BlockPos max;
        /** Les chunks de ses blocs et de leurs voisins. */
        private long[] chunks;
        private boolean leaking;
        /** Rebouché, son air revient par la règle d'un mod. */
        private boolean refilling;
        private boolean dirty;
        /** Aucun contrôle avant ce tick : un piston n'a pas fini de bouger, une explosion de détruire. */
        private long notBefore;
        /** Le tick du dernier contrôle ; très ancien : jamais depuis le démarrage. */
        private long checked = Integer.MIN_VALUE;
        /** Ses balayages depuis le démarrage, pour les essais. */
        private long scans;
    }

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final Map<UUID, Tracked> tracked = new HashMap<>();
    private final Set<Id> reported = new HashSet<>();
    private List<AirtightRule> rules;
    /** La révision des zones à la dernière lecture : rien n'est relu tant qu'elle ne bouge pas. */
    private long seen = -1;

    VolumeServiceImpl(SpaceServer space) {
        this.space = space;
    }

    long scans(UUID id) {
        refresh();
        Tracked volume = tracked.get(id);
        return volume == null ? 0 : volume.scans;
    }

    // Ce que les mods appellent

    @Override
    public Volume detect(ServerLevel level, BlockPos inside) {
        onServerThread();
        return view(scan(level, inside.immutable()), inside);
    }

    @Override
    public Zone pressurize(ServerLevel level, BlockPos inside, Environment environment) {
        return add(null, level, inside, environment);
    }

    @Override
    public Zone pressurize(Owner owner, ServerLevel level, BlockPos inside, Environment environment) {
        return add(Objects.requireNonNull(owner, "owner"), level, inside, environment);
    }

    private Zone add(@Nullable Owner owner, ServerLevel level, BlockPos inside, Environment environment) {
        onServerThread();
        BlockPos origin = inside.immutable();
        VolumeScan.Result found = scan(level, origin);
        if (!found.sealed()) {
            throw new IllegalStateException("the volume at " + origin.toShortString() + " is not sealed: "
                    + positions(found.leaks()));
        }
        CompoundTag data = EnvironmentOverride.data(environment);
        CompoundTag state = new CompoundTag();
        state.putInt("x", origin.getX());
        state.putInt("y", origin.getY());
        state.putInt("z", origin.getZ());
        data.put(STATE, state);
        Anchor anchor = new Anchor(Ref.level(Convert.dimension(level)),
                Motion.fixed(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5));
        ZoneShape shape = shape(found, origin);
        Zone zone = owner == null ? space.zones().create(EnvironmentOverride.TYPE, anchor, shape, data)
                : space.zones().create(owner, EnvironmentOverride.TYPE, anchor, shape, data);
        refresh();
        Tracked volume = tracked.get(zone.id());
        if (volume != null) {
            volume.checked = space.server().getTickCount();
        }
        post(level, zone, VolumeEvent.Kind.SEALED);
        return zone;
    }

    @Override
    public Zone setEnvironment(Zone volume, Environment environment) {
        onServerThread();
        ZoneRecord record = volume(volume);
        CompoundTag data = EnvironmentOverride.data(environment);
        data.put(STATE, Convert.tag(record.data().bytes()).getCompound(STATE));
        return space.zones().setData(record.id(), data);
    }

    @Override
    public void release(Zone volume) {
        onServerThread();
        space.zones().remove(volume(volume).id());
    }

    @Override
    public Optional<Volume> recheck(Zone zone) {
        onServerThread();
        volume(zone);
        Tracked volume = tracked.get(zone.id());
        volume.checked = space.server().getTickCount();
        VolumeScan.Result found = check(volume);
        return found == null ? Optional.empty() : Optional.of(view(found, volume.origin));
    }

    @Override
    public int recheck(ServerLevel level, BlockPos pos) {
        onServerThread();
        return changed(Objects.requireNonNull(level, "level"), Objects.requireNonNull(pos, "pos"));
    }

    @Override
    public Collection<Zone> volumes() {
        onServerThread();
        refresh();
        return tracked.keySet().stream().sorted().map(id -> space.zones().get(id).orElseThrow()).toList();
    }

    @Override
    public boolean leaking(Zone volume) {
        onServerThread();
        return Convert.tag(volume(volume).data().bytes()).getCompound(STATE).getBoolean("leaking");
    }

    /** Vrai si cette zone est un volume pressurisé : elle porte son état. */
    static boolean isVolume(ZoneRecord record) {
        return record.type().equals(EnvironmentOverride.TYPE) && record.shape().equals(ZoneShapes.CELLS)
                && Convert.tag(record.data().bytes()).contains(STATE, Tag.TAG_COMPOUND);
    }

    /**
     * Les nouvelles données d'une zone : un volume garde son état tel qu'il est maintenant. Sans lui plus rien ne le
     * recontrôlerait ; celui que porte une copie des données est peut-être périmé (une fuite repartie de zéro), et une
     * clé {@code volume} d'un mod remplacerait sa place.
     */
    static CompoundTag keepingState(ZoneRecord record, CompoundTag data) {
        if (!isVolume(record)) {
            return data;
        }
        CompoundTag kept = data.copy();
        kept.put(STATE, Convert.tag(record.data().bytes()).getCompound(STATE));
        return kept;
    }

    /** L'enregistrement de ce volume, tel qu'il est maintenant. */
    private ZoneRecord volume(Zone zone) {
        refresh();
        Tracked volume = tracked.get(zone.id());
        if (volume == null) {
            throw new IllegalArgumentException("zone " + zone.id() + " is not a volume");
        }
        return volume.record;
    }

    // L'index

    private void refresh() {
        long revision = space.zones().revision();
        if (revision == seen) {
            return;
        }
        seen = revision;
        Set<UUID> present = new HashSet<>();
        for (ZoneRecord record : space.zones().stored()) {
            if (!record.type().equals(EnvironmentOverride.TYPE) || !record.shape().equals(ZoneShapes.CELLS)) {
                continue;
            }
            Tracked volume = tracked.get(record.id());
            if (volume != null && volume.record == record) {
                present.add(record.id());
                continue;
            }
            Tracked read = volume == null ? new Tracked() : volume;
            try {
                if (read(read, record)) {
                    tracked.put(record.id(), read);
                    present.add(record.id());
                }
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Volume {} cannot be read: kept, not checked", record.id(), e);
            }
        }
        tracked.keySet().retainAll(present);
    }

    /** Remplit ce qu'on sait du volume ; faux si cette zone n'en est pas un. */
    private boolean read(Tracked volume, ZoneRecord record) {
        CompoundTag data = Convert.tag(record.data().bytes());
        if (!data.contains(STATE, Tag.TAG_COMPOUND) || !record.anchor().around().kind().equals(Ref.LEVEL)) {
            return false;
        }
        CompoundTag state = data.getCompound(STATE);
        int[] runs = runs(record.shapeParams());
        BlockPos origin = new BlockPos(state.getInt("x"), state.getInt("y"), state.getInt("z"));
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        Set<Long> chunks = new HashSet<>();
        for (int i = 0; i + 3 < runs.length; i += 4) {
            minX = Math.min(minX, runs[i]);
            maxX = Math.max(maxX, runs[i] + runs[i + 3] - 1);
            minY = Math.min(minY, runs[i + 1]);
            maxY = Math.max(maxY, runs[i + 1]);
            minZ = Math.min(minZ, runs[i + 2]);
            maxZ = Math.max(maxZ, runs[i + 2]);
            for (int x = (origin.getX() + runs[i] - 1) >> 4; x <= (origin.getX() + runs[i] + runs[i + 3]) >> 4; x++) {
                for (int z = (origin.getZ() + runs[i + 2] - 1) >> 4; z <= (origin.getZ() + runs[i + 2] + 1) >> 4; z++) {
                    chunks.add(ChunkPos.asLong(x, z));
                }
            }
        }
        volume.record = record;
        volume.dimension = Id.parse(record.anchor().around().key());
        volume.origin = origin;
        volume.min = origin.offset(minX, minY, minZ);
        volume.max = origin.offset(maxX, maxY, maxZ);
        volume.chunks = chunks.stream().mapToLong(Long::longValue).toArray();
        volume.leaking = state.getBoolean("leaking");
        volume.refilling = state.contains("refill", Tag.TAG_ANY_NUMERIC);
        return true;
    }

    /** Les suites de cellules de paramètres de la forme {@code eriniumspace:cells}. */
    static int[] runs(String params) {
        JsonArray array = JsonParser.parseString(params).getAsJsonObject().getAsJsonArray("runs");
        int[] runs = new int[array.size()];
        for (int i = 0; i < runs.length; i++) {
            runs[i] = array.get(i).getAsInt();
        }
        return runs;
    }

    // Les contrôles

    /**
     * Un bloc est cassé ou posé : les volumes dont la boîte, élargie d'un bloc, le contient sont à revoir ; rend leur
     * nombre.
     */
    int changed(ServerLevel level, BlockPos pos) {
        refresh();
        int marked = 0;
        Id dimension = Convert.dimension(level);
        for (Tracked volume : tracked.values()) {
            if (volume.dimension.equals(dimension) && pos.getX() >= volume.min.getX() - 1
                    && pos.getX() <= volume.max.getX() + 1 && pos.getY() >= volume.min.getY() - 1
                    && pos.getY() <= volume.max.getY() + 1 && pos.getZ() >= volume.min.getZ() - 1
                    && pos.getZ() <= volume.max.getZ() + 1) {
                volume.dirty = true;
                marked++;
            }
        }
        return marked;
    }

    /**
     * Des blocs vont bouger ou sauter sans être cassés ni posés : les volumes dont la boîte, élargie d'un bloc, en
     * contient un sont à revoir, dans {@code delayTicks} ticks au plus tôt. Le coût suit le nombre de volumes, pas leur
     * taille ; les contrôles eux-mêmes restent dans {@code environment.volume.blocksPerTick}.
     */
    void moved(ServerLevel level, Collection<BlockPos> positions, int delayTicks) {
        refresh();
        if (tracked.isEmpty() || positions.isEmpty()) {
            return;
        }
        Id dimension = Convert.dimension(level);
        AABB all = positions.stream().map(AABB::new).reduce(AABB::minmax).orElseThrow();
        for (Tracked volume : tracked.values()) {
            if (!volume.dimension.equals(dimension)) {
                continue;
            }
            AABB around = new AABB(volume.min.getX() - 1, volume.min.getY() - 1, volume.min.getZ() - 1,
                    volume.max.getX() + 2, volume.max.getY() + 2, volume.max.getZ() + 2);
            if (all.intersects(around) && positions.stream().anyMatch(pos -> around.contains(pos.getX() + 0.5,
                    pos.getY() + 0.5, pos.getZ() + 0.5))) {
                // Une horloge à pistons ne repousse pas sans fin le contrôle d'un volume déjà à revoir.
                if (!volume.dirty) {
                    volume.notBefore = space.server().getTickCount() + delayTicks;
                }
                volume.dirty = true;
            }
        }
    }

    /** Recontrôle les volumes dus, les plus anciens d'abord, dans le budget de blocs du tick. */
    void tick() {
        refresh();
        if (tracked.isEmpty()) {
            return;
        }
        long now = space.server().getTickCount();
        if (now % REFILL_TICKS == 0) {
            refills();
        }
        long period = SpaceConfig.VOLUME_RECHECK_SECONDS.get() * 20L;
        long soonest = SpaceConfig.VOLUME_MIN_RECHECK_TICKS.get();
        List<Map.Entry<UUID, Tracked>> due = new ArrayList<>();
        for (Map.Entry<UUID, Tracked> entry : tracked.entrySet()) {
            Tracked volume = entry.getValue();
            if (now >= volume.notBefore && now - volume.checked >= (volume.dirty ? soonest : period)) {
                due.add(entry);
            }
        }
        due.sort(Comparator.<Map.Entry<UUID, Tracked>>comparingLong(entry -> entry.getValue().checked)
                .thenComparing(Map.Entry::getKey));
        long budget = SpaceConfig.VOLUME_BLOCKS_PER_TICK.get();
        for (Map.Entry<UUID, Tracked> entry : due) {
            if (budget <= 0) {
                return;
            }
            UUID id = entry.getKey();
            Tracked volume = entry.getValue();
            // Un écouteur a pu retirer ou changer des volumes depuis le début de ce tick.
            refresh();
            if (tracked.get(id) != volume) {
                continue;
            }
            volume.checked = now;
            int[] visited = new int[1];
            SpaceServer.guard("volume " + id, () -> {
                VolumeScan.Result found = check(volume);
                visited[0] = found == null ? 0 : Math.max(1, found.visited());
            });
            budget -= visited[0];
        }
    }

    /** Un pas de remplissage de chaque volume qui se remplit. */
    private void refills() {
        for (Map.Entry<UUID, Tracked> entry : tracked.entrySet().stream().filter(each -> each.getValue().refilling)
                .sorted(Map.Entry.comparingByKey()).toList()) {
            SpaceServer.guard("refill of volume " + entry.getKey(), () -> {
                // Une règle a pu retirer ou changer des volumes depuis le début de ce tick.
                refresh();
                Tracked volume = tracked.get(entry.getKey());
                if (volume != null && volume.refilling) {
                    refill(entry.getKey(), volume);
                }
            });
        }
    }

    private void refill(UUID id, Tracked volume) {
        ServerLevel level = space.server().getLevel(Convert.levelKey(volume.dimension));
        if (level == null || !loaded(level, volume)) {
            return;
        }
        CompoundTag data = Convert.tag(volume.record.data().bytes());
        double current = data.getCompound(STATE).getDouble("refill");
        double target = ZoneLayer.said(data).pressure();
        RefillRule rule = space.environment().refillRule(level, volume.origin);
        double next = target;
        if (rule != null) {
            Zone zone = space.zones().get(id).orElseThrow();
            next = ModCalls.ask("refill rule", current, () -> rule
                    .refill(new RefillRule.Refill(level, zone, current, target, REFILL_TICKS / 20.0)));
        }
        // La règle a pu changer les données du volume (sa réserve), ou le retirer : elles sont relues.
        Zone after = space.zones().get(id).orElse(null);
        if (after == null) {
            return;
        }
        data = after.data();
        CompoundTag state = data.getCompound(STATE);
        if (!state.contains("refill", Tag.TAG_ANY_NUMERIC) || Double.isNaN(next)) {
            return;
        }
        // Atteint ou dépassé, d'un côté comme de l'autre : le volume est plein.
        if (Double.isNaN(target) || (next - target) * (current - target) <= 0) {
            state.remove("refill");
        } else if (next != current) {
            state.putDouble("refill", next);
        } else {
            return;
        }
        data.put(STATE, state);
        space.zones().replace(id, data);
    }

    /** Balaie ce volume et enregistre ce qui a changé ; {@code null} si ses chunks ne sont pas là. */
    @Nullable
    private VolumeScan.Result check(Tracked volume) {
        ServerLevel level = space.server().getLevel(Convert.levelKey(volume.dimension));
        if (level == null || !loaded(level, volume)) {
            return null;
        }
        volume.dirty = false;
        MinecraftAirtight grid = grid(level);
        BlockPos start = start(grid, volume);
        VolumeScan.Result found = start == null
                ? new VolumeScan.Result(false, List.of(), List.of(), 1) : scan(grid, start);
        volume.scans++;
        apply(level, volume, found);
        return found;
    }

    /** Les chunks du volume et de son bord sont là : sinon il garde son état, rien n'est chargé. */
    private static boolean loaded(ServerLevel level, Tracked volume) {
        for (long chunk : volume.chunks) {
            if (level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) == null) {
                return false;
            }
        }
        return true;
    }

    /** Le bloc de la place du volume ; s'il a été bouché, le premier de ses blocs qui ne l'est pas. */
    @Nullable
    private BlockPos start(MinecraftAirtight grid, Tracked volume) {
        if (!grid.full(volume.origin)) {
            return volume.origin;
        }
        int[] runs = runs(volume.record.shapeParams());
        for (int i = 0; i + 3 < runs.length; i += 4) {
            for (int x = 0; x < runs[i + 3]; x++) {
                BlockPos cell = volume.origin.offset(runs[i] + x, runs[i + 1], runs[i + 2]);
                if (!grid.full(cell)) {
                    return cell;
                }
            }
        }
        return null;
    }

    private void apply(ServerLevel level, Tracked volume, VolumeScan.Result found) {
        ZoneRecord record = volume.record;
        CompoundTag data = Convert.tag(record.data().bytes());
        CompoundTag state = data.getCompound(STATE);
        if (found.sealed()) {
            ZoneShape shape = shape(found, volume.origin);
            boolean restored = volume.leaking;
            if (!restored && shape.params().equals(record.shapeParams())) {
                return;
            }
            if (restored) {
                // Sans règle d'un mod, l'air revient aussitôt.
                if (space.environment().refillRule(level, volume.origin) != null) {
                    double current = space.environment().at(level, volume.origin).pressure();
                    double target = ZoneLayer.said(data).pressure();
                    if (!Double.isNaN(current) && !Double.isNaN(target) && current != target) {
                        state.putDouble("refill", current);
                    }
                }
                state.remove("leaking");
                state.remove("since");
                state.remove("from");
                data.put(STATE, state);
            }
            Zone zone = space.zones().replace(record.id(), shape, data);
            if (restored) {
                post(level, zone, VolumeEvent.Kind.RESTORED);
            }
        } else if (!volume.leaking) {
            if (state.contains("refill", Tag.TAG_ANY_NUMERIC)) {
                state.putDouble("from", state.getDouble("refill"));
                state.remove("refill");
            }
            state.putBoolean("leaking", true);
            state.putLong("since", space.server().overworld().getGameTime());
            post(level, space.zones().replace(record.id(), data), VolumeEvent.Kind.LEAKING);
        }
    }

    // Le balayage

    private MinecraftAirtight grid(ServerLevel level) {
        if (rules == null) {
            // La priorité est lue une fois ; les règles sont toutes déclarées quand un serveur tourne.
            Map<AirtightRule, Integer> priorities = new HashMap<>();
            for (AirtightRule rule : types.airtightRules.all()) {
                priorities.put(rule, ModCalls.ask("priority of airtight rule " + rule.id(), 0, rule::priority));
            }
            rules = priorities.keySet().stream().sorted(Comparator.<AirtightRule>comparingInt(priorities::get)
                    .thenComparing(rule -> rule.id().toString())).toList();
        }
        return new MinecraftAirtight(level, rules, (id, error) -> {
            if (reported.add(id)) {
                EriniumSpace.LOGGER.error("Airtight rule {} failed, the engine's rule answers; said once", id, error);
            }
        });
    }

    private VolumeScan.Result scan(ServerLevel level, BlockPos inside) {
        MinecraftAirtight grid = grid(level);
        if (grid.full(inside)) {
            throw new IllegalArgumentException("the block at " + inside.toShortString() + " holds the air on every face");
        }
        return scan(grid, inside);
    }

    private static VolumeScan.Result scan(MinecraftAirtight grid, BlockPos inside) {
        return VolumeScan.scan(grid, grid::outside, new VolumeScan.Cell(inside.getX(), inside.getY(), inside.getZ()),
                SpaceConfig.VOLUME_MAX_BLOCKS.get());
    }

    /** La forme de ces blocs, depuis la place du volume. */
    private static ZoneShape shape(VolumeScan.Result found, BlockPos origin) {
        return ZoneShapes.cells(found.cells().stream().map(cell -> new BlockPos(cell.x() - origin.getX(),
                cell.y() - origin.getY(), cell.z() - origin.getZ())).toList());
    }

    private static List<BlockPos> positions(List<VolumeScan.Cell> cells) {
        return cells.stream().map(cell -> new BlockPos(cell.x(), cell.y(), cell.z())).toList();
    }

    private static Volume view(VolumeScan.Result found, BlockPos inside) {
        List<BlockPos> cells = positions(found.cells());
        List<BlockPos> leaks = positions(found.leaks());
        AABB bounds = cells.stream().map(AABB::new).reduce(AABB::minmax)
                .orElseGet(() -> new AABB(inside, inside));
        return new Volume() {
            @Override
            public boolean sealed() {
                return found.sealed();
            }

            @Override
            public int blocks() {
                return cells.size();
            }

            @Override
            public Collection<BlockPos> cells() {
                return cells;
            }

            @Override
            public List<BlockPos> leaks() {
                return leaks;
            }

            @Override
            public AABB bounds() {
                return bounds;
            }
        };
    }

    /** Annoncé une fois enregistré : un lot abandonné n'annonce rien. */
    private void post(ServerLevel level, Zone zone, VolumeEvent.Kind kind) {
        space.simulation().store().afterCommit(() -> {
            try {
                MinecraftForge.EVENT_BUS.post(new VolumeEvent(level, zone, kind));
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("A listener of VolumeEvent failed", e);
            }
        });
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }
}
