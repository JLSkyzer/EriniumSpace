package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.structures.StructureEndEvent;
import fr.eriniumgroup.space.api.structures.StructureEvent;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureProgressEvent;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.Mirror;
import fr.eriniumgroup.space.core.blueprint.Transform;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.BatchSizer;
import fr.eriniumgroup.space.core.structures.Pacing;
import fr.eriniumgroup.space.core.structures.UndoJournal;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;

/**
 * Une pose ou un déplacement en cours. Chaque tick : le lot déjà préparé est écrit dans le monde (son journal est alors
 * sur le disque), le suivant est préparé (ce qu'il va écraser est lu, puis ajouté au journal et forcé jusqu'au disque hors du
 * fil du serveur). Voir {@code StructureService} pour ce que cela garantit.
 *
 * <p>Un déplacement lit d'abord la source dans un plan, le pose à la cible, <b>puis</b> efface la source : les entités, puis
 * les blocs.
 */
public final class PlacementJob implements StructureJob<StructureResult>, Work {
    /** Au bout de ce nombre de ticks sans tous les chunks, le travail échoue : le serveur ne tient plus ce qu'il devait. */
    private static final int UNLOADED_TICKS = 1200;
    private static final int ENTITIES_PER_BATCH = 16;
    private static final int MIN_BATCH = 8;
    private static final int FIRST_BATCH = 64;

    private enum Phase {
        READING, BLOCKS, ENTITIES, ERASING_ENTITIES, ERASING, COMMITTING, ROLLING_BACK, ENDED
    }

    /** Un lot : ce qu'il va écraser est au journal (en route vers le disque), de quoi l'écrire dans le monde. */
    private record Item(UndoJournal.Entry entry, Id dimension, Consumer<ServerLevel> apply, int positions,
            CompletableFuture<Void> written) {
    }

    /** Ce que le service donne à un travail. */
    record Spec(UndoJournal.Kind kind, Id dimension, Box target, @Nullable Id sourceDimension, @Nullable Box source,
            @Nullable Blueprint plan, Transform transform, int[] origin, boolean replace, int pace, @Nullable UUID owner) {
    }

    private final StructureServiceImpl service;
    private final UUID id = UUID.randomUUID();
    private final Spec spec;
    private final Path file;
    private final List<UUID> holds = new ArrayList<>();
    private final List<String> skipped = new ArrayList<>();
    private final Map<String, Integer> unknownBlocks = new TreeMap<>();
    private final List<UndoJournal.Batch> done = new ArrayList<>();
    private final CompletableFuture<StructureResult> result = new CompletableFuture<>();
    private final Pacing pacing;
    private final BatchSizer sizer;
    private final Map<BlockState, String> names = new IdentityHashMap<>();
    @Nullable
    private ZoneReader reader;
    @Nullable
    private Blueprint.Builder readerBuilder;
    @Nullable
    private Blueprint plan;
    private List<UUID> toErase = List.of();
    private BlockState[] palette = new BlockState[0];
    private short[] cells = new short[0];
    private long volume;
    private int sizeX;
    private int sizeZ;
    private long cursor;
    private int dataAt;
    private int entityAt;
    private int eraseAt;
    private State state = State.QUEUED;
    private Phase phase;
    private State finalState = State.FAILED;
    @Nullable
    private String failure;
    @Nullable
    private Item pending;
    @Nullable
    private CompletableFuture<Void> committing;
    @Nullable
    private Undo undo;
    private boolean journaled;
    private int waiting;
    private int placed;
    private int replaced;
    private int entities;
    private long journalBytes;
    private int maxBatch;
    private int batches;
    private int ticks;
    private long workNanos;
    private long maxStepNanos;
    private Phase maxStepPhase = Phase.READING;

    PlacementJob(StructureServiceImpl service, Spec spec) {
        this.service = service;
        this.spec = spec;
        this.file = service.journalFile(id);
        this.pacing = new Pacing(spec.pace());
        int cap = Math.max(1, SpaceConfig.STRUCTURES_BLOCKS_PER_TICK.get());
        this.sizer = new BatchSizer(Math.min(MIN_BATCH, cap), Math.min(FIRST_BATCH, cap), cap);
        if (spec.kind() == UndoJournal.Kind.MOVE) {
            this.phase = Phase.READING;
            Box source = spec.source();
            this.readerBuilder = Blueprint.builder(source.maxX() - source.minX() + 1, source.maxY() - source.minY() + 1,
                    source.maxZ() - source.minZ() + 1);
            readerBuilder.dataVersion(net.minecraft.SharedConstants.getCurrentVersion().getDataVersion().getVersion());
            this.reader = new ZoneReader(source, null, true, readerBuilder, this::note);
        } else {
            this.phase = Phase.BLOCKS;
            enter(spec.plan());
        }
    }

    // StructureJob

    @Override
    public UUID id() {
        return id;
    }

    @Override
    public State state() {
        return state;
    }

    @Override
    public double progress() {
        return switch (phase) {
            case READING -> 0.2 * reader.progress();
            case BLOCKS -> base() + share() * 0.9 * cursor / Math.max(1, volume);
            case ENTITIES -> base() + share() * 0.9;
            case ERASING_ENTITIES, ERASING -> 0.6 + 0.35 * eraseProgress();
            case COMMITTING -> 0.97;
            case ROLLING_BACK -> undo == null ? 0 : 1 - undo.progress();
            case ENDED -> state == State.DONE ? 1.0 : 0;
        };
    }

    private double base() {
        return spec.kind() == UndoJournal.Kind.MOVE ? 0.2 : 0;
    }

    private double share() {
        return spec.kind() == UndoJournal.Kind.MOVE ? 0.4 : 0.95;
    }

    private double eraseProgress() {
        Box source = spec.source();
        long total = (long) (source.maxX() - source.minX() + 1) * (source.maxY() - source.minY() + 1)
                * (source.maxZ() - source.minZ() + 1);
        return phase == Phase.ERASING ? (double) cursor / total : 0;
    }

    @Override
    public Optional<String> failure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public List<String> notes() {
        service.onServerThread();
        return List.copyOf(skipped);
    }

    @Override
    public CompletableFuture<StructureResult> result() {
        return result;
    }

    @Override
    public void cancel() {
        service.onServerThread();
        if (phase == Phase.ENDED || phase == Phase.ROLLING_BACK || phase == Phase.COMMITTING) {
            return;
        }
        beginRollback(State.CANCELLED, null);
        rollbackNow();
    }

    // Pour le service et les essais

    @Override
    public boolean ended() {
        return phase == Phase.ENDED;
    }

    @Override
    public StructureJob<?> job() {
        return this;
    }

    @Nullable
    UUID owner() {
        return spec.owner();
    }

    void hold(UUID hold) {
        holds.add(hold);
    }

    Spec spec() {
        return spec;
    }

    /** {@return le fichier du journal de ce travail, qui n'existe que tant que le travail n'est pas fini} */
    public Path journal() {
        return file;
    }

    /** {@return le plus de places qu'une tranche a écrites dans un tick, depuis le début} */
    public int maxBatch() {
        return maxBatch;
    }

    /** {@return le nombre de tranches écrites dans le monde} */
    public int batches() {
        return batches;
    }

    /** {@return le nombre de ticks où le travail a avancé} */
    public int ticks() {
        return ticks;
    }

    /** {@return les octets ajoutés au journal} */
    public long journalBytes() {
        return journalBytes;
    }

    /** {@return le temps passé sur le fil du serveur par le travail, en nanosecondes} */
    public long workNanos() {
        return workNanos;
    }

    /** {@return le plus long pas du travail sur le fil du serveur, en nanosecondes} */
    public long maxStepNanos() {
        return maxStepNanos;
    }

    /** {@return la phase où le plus long pas a eu lieu} */
    public String maxStepPhase() {
        return maxStepPhase.name();
    }

    // Un pas

    @Override
    public void step() {
        if (phase == Phase.ENDED) {
            return;
        }
        long start = System.nanoTime();
        Phase before = phase;
        try {
            if (state == State.QUEUED) {
                state = State.RUNNING;
            }
            switch (phase) {
                case READING -> read();
                case BLOCKS, ENTITIES, ERASING_ENTITIES, ERASING -> write();
                case COMMITTING -> commit();
                case ROLLING_BACK -> rollback();
                default -> {
                }
            }
        } catch (RuntimeException e) {
            fail(e);
        }
        long spent = System.nanoTime() - start;
        workNanos += spent;
        if (spent > maxStepNanos) {
            maxStepNanos = spent;
            maxStepPhase = before;
        }
    }

    @Nullable
    private ServerLevel level(Id dimension) {
        return service.level(dimension);
    }

    private ServerLevel require(Id dimension) {
        ServerLevel level = level(dimension);
        if (level == null) {
            throw new IllegalStateException("the world " + dimension + " is gone");
        }
        return level;
    }

    /** Vrai si les chunks de la zone sont là ; sinon compte le retard et échoue passé la limite. */
    private boolean ready(ServerLevel level, Box zone, boolean withEntities) {
        if (Undo.ready(level, zone, withEntities)) {
            waiting = 0;
            return true;
        }
        if (++waiting > UNLOADED_TICKS) {
            throw new IllegalStateException("the chunks of the zone were not loaded for " + UNLOADED_TICKS + " ticks");
        }
        return false;
    }

    // Lire la source d'un déplacement

    private void read() {
        ServerLevel level = require(spec.sourceDimension());
        if (!ready(level, spec.source(), true)) {
            return;
        }
        long deadline = System.nanoTime() + service.share();
        if (reader.readBlocks(level, deadline)) {
            reader.takeEntities(level);
            toErase = List.copyOf(reader.taken());
            Blueprint read = readerBuilder.build();
            enter(read);
            phase = Phase.BLOCKS;
        }
    }

    /** Prend ce plan comme celui qu'on pose : sa palette est lue une fois. */
    private void enter(Blueprint blueprint) {
        this.plan = blueprint;
        this.cells = blueprint.blocks();
        this.sizeX = blueprint.sizeX();
        this.sizeZ = blueprint.sizeZ();
        this.volume = blueprint.volume();
        ServerLevel level = require(spec.dimension());
        Cells.Parser parser = new Cells.Parser(level);
        List<String> texts = blueprint.palette();
        this.palette = new BlockState[texts.size()];
        for (int i = 1; i < palette.length; i++) {
            palette[i] = parser.parse(texts.get(i));
        }
    }

    // Écrire

    private void write() {
        ticks++;
        boolean blocksOfTarget = phase == Phase.BLOCKS || phase == Phase.ENTITIES;
        Id dimension = blocksOfTarget ? spec.dimension() : spec.sourceDimension();
        Box zone = blocksOfTarget ? spec.target() : spec.source();
        ServerLevel level = require(dimension);
        if (!ready(level, zone, true)) {
            return;
        }
        long start = System.nanoTime();
        int appliedNow = 0;
        if (pending != null) {
            if (!pending.written().isDone()) {
                return;
            }
            try {
                pending.written().join();
            } catch (CompletionException e) {
                throw new IllegalStateException("the undo journal cannot be written: "
                        + (e.getCause() != null ? e.getCause().getMessage() : e.getMessage()), e);
            }
            Item item = pending;
            pending = null;
            item.apply().accept(require(item.dimension()));
            if (item.entry() instanceof UndoJournal.Batch batch) {
                done.add(batch);
            }
            appliedNow = item.positions();
            batches++;
            maxBatch = Math.max(maxBatch, appliedNow);
            if (progressCancelled()) {
                return;
            }
        }
        int preparedNow = 0;
        long budget = service.share();
        while (pending == null && phase != Phase.COMMITTING && phase != Phase.ROLLING_BACK && phase != Phase.ENDED) {
            int cap = Math.max(1, SpaceConfig.STRUCTURES_BLOCKS_PER_TICK.get());
            int grant = pacing.grant(cap);
            if (grant <= 0) {
                break;
            }
            long left = budget - (System.nanoTime() - start);
            int want = Math.min(grant, sizer.next(Math.max(left, 1)));
            ServerLevel here = require(phase == Phase.BLOCKS || phase == Phase.ENTITIES ? spec.dimension()
                    : spec.sourceDimension());
            Item item = prepare(here, want);
            if (item != null) {
                pending = item;
                preparedNow = item.positions();
                pacing.spent(preparedNow);
                break;
            }
            if (System.nanoTime() - start >= budget) {
                break;
            }
        }
        if (appliedNow > 0 || preparedNow > 0) {
            sizer.observe(Math.max(appliedNow, preparedNow), System.nanoTime() - start);
        }
    }

    /** Vrai si un écouteur a annulé le travail à cet avancement : il est défait. */
    private boolean progressCancelled() {
        if (phase == Phase.COMMITTING) {
            return false;
        }
        StructureProgressEvent event = new StructureProgressEvent(this, kind(), spec.dimension(), spec.target(),
                Math.min(progress(), 0.999));
        try {
            if (MinecraftForge.EVENT_BUS.post(event)) {
                failure = "a listener cancelled the job at " + (int) (progress() * 100) + "%";
                beginRollback(State.FAILED, failure);
                return true;
            }
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("A listener of StructureProgressEvent failed: the job is undone", e);
            failure = "a listener of StructureProgressEvent failed (" + e + "): the job is undone";
            beginRollback(State.FAILED, failure);
            return true;
        }
        return false;
    }

    private StructureEvent.Kind kind() {
        return spec.kind() == UndoJournal.Kind.MOVE ? StructureEvent.Kind.MOVE : StructureEvent.Kind.PLACE;
    }

    /** Prépare le lot suivant, ou passe à la phase d'après ; {@code null} s'il n'y a rien à écrire pour l'instant. */
    @Nullable
    private Item prepare(ServerLevel level, int want) {
        switch (phase) {
            case BLOCKS -> {
                Item item = prepareBlocks(level, want);
                if (item != null) {
                    return item;
                }
                if (cursor >= volume) {
                    phase = Phase.ENTITIES;
                    entityAt = 0;
                }
                return null;
            }
            case ENTITIES -> {
                Item item = prepareEntities(level, Math.min(want, ENTITIES_PER_BATCH));
                if (item != null) {
                    return item;
                }
                if (entityAt >= plan.entities().size()) {
                    if (spec.kind() == UndoJournal.Kind.MOVE) {
                        phase = Phase.ERASING_ENTITIES;
                        eraseAt = 0;
                        return journalOnly(new UndoJournal.PhaseDone(0));
                    }
                    startCommit();
                }
                return null;
            }
            case ERASING_ENTITIES -> {
                Item item = prepareEraseEntities(level, Math.min(want, ENTITIES_PER_BATCH));
                if (item != null) {
                    return item;
                }
                if (eraseAt >= toErase.size()) {
                    phase = Phase.ERASING;
                    cursor = 0;
                }
                return null;
            }
            case ERASING -> {
                Item item = prepareErase(level, want);
                if (item != null) {
                    return item;
                }
                if (cursor >= sourceVolume()) {
                    startCommit();
                }
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    private long sourceVolume() {
        Box source = spec.source();
        return (long) (source.maxX() - source.minX() + 1) * (source.maxY() - source.minY() + 1)
                * (source.maxZ() - source.minZ() + 1);
    }

    private String name(BlockState block) {
        return names.computeIfAbsent(block, BlockStateParser::serialize);
    }

    private Item prepareBlocks(ServerLevel level, int want) {
        List<UndoJournal.Cell> originals = new ArrayList<>();
        List<BlockState> wanted = new ArrayList<>();
        List<byte[]> data = new ArrayList<>();
        int scanLimit = Math.max(256, want * 4);
        int scanned = 0;
        int newPlaced = 0;
        int newReplaced = 0;
        List<fr.eriniumgroup.space.core.blueprint.BlockData> blockData = plan.blockData();
        int[] origin = spec.origin();
        Transform transform = spec.transform();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (cursor < volume && originals.size() < want && scanned < scanLimit) {
            int index = (int) cursor++;
            scanned++;
            int entry = cells[index] & 0xFFFF;
            if (entry == 0) {
                continue;
            }
            while (dataAt < blockData.size() && blockData.get(dataAt).index() < index) {
                dataAt++;
            }
            BlockState block = palette[entry];
            if (block == null) {
                unknownBlocks.merge(plan.palette().get(entry), 1, Integer::sum);
                continue;
            }
            boolean air = block.isAir();
            if (air && !spec.replace()) {
                continue;
            }
            byte[] newData = dataAt < blockData.size() && blockData.get(dataAt).index() == index
                    ? blockData.get(dataAt).nbt() : null;
            int x = index % sizeX;
            int z = index / sizeX % sizeZ;
            int y = index / (sizeX * sizeZ);
            int[] moved = transform.apply(plan, x, y, z);
            pos.set(origin[0] + moved[0], origin[1] + moved[1], origin[2] + moved[2]);
            BlockState old = level.getBlockState(pos);
            BlockState rotated = turn(block);
            if (!air) {
                newPlaced++;
            }
            if (!old.isAir()) {
                newReplaced++;
            }
            if (old == rotated && newData == null && !rotated.hasBlockEntity()) {
                continue;
            }
            originals.add(new UndoJournal.Cell(pos.getX(), pos.getY(), pos.getZ(), name(old), Cells.dataOf(level, pos, old)));
            wanted.add(rotated);
            data.add(newData);
        }
        placed += newPlaced;
        replaced += newReplaced;
        if (originals.isEmpty()) {
            return null;
        }
        UndoJournal.Batch batch = new UndoJournal.Batch(0, originals, List.of(), List.of());
        return journaled(batch, spec.dimension(), originals.size(), target -> {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int i = 0; i < batch.cells().size(); i++) {
                UndoJournal.Cell cell = batch.cells().get(i);
                at.set(cell.x(), cell.y(), cell.z());
                Cells.put(target, at, wanted.get(i), data.get(i));
            }
        });
    }

    /** L'état tel qu'il est une fois le plan retourné puis tourné. */
    private BlockState turn(BlockState block) {
        Transform transform = spec.transform();
        BlockState mirrored = switch (transform.mirror()) {
            case NONE -> block;
            case LEFT_RIGHT -> block.mirror(net.minecraft.world.level.block.Mirror.LEFT_RIGHT);
            case FRONT_BACK -> block.mirror(net.minecraft.world.level.block.Mirror.FRONT_BACK);
        };
        return mirrored.rotate(rotation(transform));
    }

    private static Rotation rotation(Transform transform) {
        return switch (transform.quarterTurns()) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    private static net.minecraft.world.level.block.Mirror mirror(Transform transform) {
        Mirror mirror = transform.mirror();
        return switch (mirror) {
            case NONE -> net.minecraft.world.level.block.Mirror.NONE;
            case LEFT_RIGHT -> net.minecraft.world.level.block.Mirror.LEFT_RIGHT;
            case FRONT_BACK -> net.minecraft.world.level.block.Mirror.FRONT_BACK;
        };
    }

    private Item prepareEntities(ServerLevel level, int want) {
        List<Entity> fresh = new ArrayList<>();
        List<UUID> created = new ArrayList<>();
        var all = plan.entities();
        Transform transform = spec.transform();
        int[] origin = spec.origin();
        while (entityAt < all.size() && fresh.size() < want) {
            var data = all.get(entityAt++);
            CompoundTag tag;
            try {
                tag = Nbts.tag(data.nbt());
            } catch (IllegalArgumentException e) {
                skipped.add("an entity of the plan cannot be read (" + e.getMessage() + "): not placed");
                continue;
            }
            String type = tag.getString("id");
            if (tag.contains("Leash")) {
                tag.remove("Leash");
                skipped.add("the leash of a " + type + " is not carried: the creature is placed free");
            }
            double[] moved = transform.apply(plan, data.x(), data.y(), data.z());
            double x = origin[0] + moved[0];
            double y = origin[1] + moved[1];
            double z = origin[2] + moved[2];
            ListTag position = new ListTag();
            position.add(DoubleTag.valueOf(x));
            position.add(DoubleTag.valueOf(y));
            position.add(DoubleTag.valueOf(z));
            tag.put("Pos", position);
            Entity entity;
            try {
                entity = EntityType.loadEntityRecursive(tag, level, e -> e);
            } catch (RuntimeException e) {
                entity = null;
            }
            if (entity == null) {
                skipped.add("an entity of type " + type + " is unknown to this server or cannot be created: not placed");
                continue;
            }
            // Le retournement d'abord, la rotation ensuite, comme pour les blocs ; la direction d'un cadre ou d'un tableau
            // tourne avec eux.
            float yaw = entity.getYRot();
            float mirrored = entity.mirror(mirror(transform));
            float turned = entity.rotate(rotation(transform));
            entity.moveTo(x, y, z, turned + (mirrored - yaw), entity.getXRot());
            entity.getSelfAndPassengers().forEach(each -> created.add(each.getUUID()));
            fresh.add(entity);
        }
        if (fresh.isEmpty()) {
            return null;
        }
        UndoJournal.Batch batch = new UndoJournal.Batch(0, List.of(), created, List.of());
        return journaled(batch, spec.dimension(), fresh.size(), target -> {
            for (Entity entity : fresh) {
                if (target.tryAddFreshEntityWithPassengers(entity)) {
                    entities++;
                } else {
                    skipped.add("an entity of type " + EntityType.getKey(entity.getType()) + " could not be added: not placed");
                }
            }
        });
    }

    private Item prepareEraseEntities(ServerLevel level, int want) {
        List<byte[]> removed = new ArrayList<>();
        List<UUID> victims = new ArrayList<>();
        while (eraseAt < toErase.size() && victims.size() < want) {
            UUID uuid = toErase.get(eraseAt++);
            Entity entity = level.getEntity(uuid);
            if (entity == null || entity.isRemoved()) {
                continue;
            }
            CompoundTag tag = new CompoundTag();
            if (!entity.save(tag)) {
                skipped.add("the entity " + EntityType.getKey(entity.getType()) + " does not save: left where it is");
                continue;
            }
            removed.add(Nbts.bytes(tag));
            victims.add(uuid);
        }
        if (victims.isEmpty()) {
            return null;
        }
        UndoJournal.Batch batch = new UndoJournal.Batch(1, List.of(), List.of(), removed);
        return journaled(batch, spec.sourceDimension(), victims.size(), source -> {
            for (UUID uuid : victims) {
                Entity entity = source.getEntity(uuid);
                if (entity != null) {
                    for (Entity each : entity.getSelfAndPassengers().toList()) {
                        each.discard();
                    }
                }
            }
        });
    }

    private Item prepareErase(ServerLevel level, int want) {
        Box source = spec.source();
        int width = source.maxX() - source.minX() + 1;
        int depth = source.maxZ() - source.minZ() + 1;
        long total = sourceVolume();
        List<UndoJournal.Cell> originals = new ArrayList<>();
        int scanLimit = Math.max(256, want * 4);
        int scanned = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (cursor < total && originals.size() < want && scanned < scanLimit) {
            long index = cursor++;
            scanned++;
            int x = (int) (index % width);
            int z = (int) (index / width % depth);
            int y = (int) (index / ((long) width * depth));
            pos.set(source.minX() + x, source.minY() + y, source.minZ() + z);
            BlockState old = level.getBlockState(pos);
            if (old.isAir() && !old.hasBlockEntity()) {
                continue;
            }
            originals.add(new UndoJournal.Cell(pos.getX(), pos.getY(), pos.getZ(), name(old), Cells.dataOf(level, pos, old)));
        }
        if (originals.isEmpty()) {
            return null;
        }
        UndoJournal.Batch batch = new UndoJournal.Batch(1, originals, List.of(), List.of());
        return journaled(batch, spec.sourceDimension(), originals.size(), from -> {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (UndoJournal.Cell cell : batch.cells()) {
                at.set(cell.x(), cell.y(), cell.z());
                Cells.put(from, at, Cells.air(), null);
            }
        });
    }

    private Item journalOnly(UndoJournal.Entry entry) {
        return journaled(entry, spec.dimension(), 0, level -> {
        });
    }

    /** Ajoute le lot au journal, hors du fil du serveur, et le garde pour l'écrire quand le disque aura répondu. */
    private Item journaled(UndoJournal.Entry entry, Id dimension, int positions, Consumer<ServerLevel> apply) {
        byte[] frame = UndoJournal.frame(entry);
        boolean first = !journaled;
        journaled = true;
        List<UndoJournal.Zone> zones = new ArrayList<>();
        zones.add(new UndoJournal.Zone(spec.dimension().toString(), spec.target()));
        if (spec.source() != null) {
            zones.add(new UndoJournal.Zone(spec.sourceDimension().toString(), spec.source()));
        }
        UndoJournal.Header header = new UndoJournal.Header(id, spec.kind(), System.currentTimeMillis() / 1000.0, zones);
        byte[] bytes;
        if (first) {
            byte[] prefix = UndoJournal.prefix(header);
            bytes = new byte[prefix.length + frame.length];
            System.arraycopy(prefix, 0, bytes, 0, prefix.length);
            System.arraycopy(frame, 0, bytes, prefix.length, frame.length);
        } else {
            bytes = frame;
        }
        journalBytes += bytes.length;
        CompletableFuture<Void> written = service.async(() -> {
            try {
                UndoJournal.append(file, bytes);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return null;
        });
        return new Item(entry, dimension, apply, positions, written);
    }

    // La fin

    private void startCommit() {
        phase = Phase.COMMITTING;
        if (!journaled) {
            return;
        }
        byte[] frame = UndoJournal.frame(new UndoJournal.Committed());
        committing = service.async(() -> {
            try {
                UndoJournal.append(file, frame);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                // La marque « fini » est au disque : le démarrage suivant n'a qu'à supprimer ce fichier.
                EriniumSpace.LOGGER.warn("Space plans: cannot delete the journal {}: {}", file, e.toString());
            }
            return null;
        });
    }

    private void commit() {
        if (committing == null) {
            finish();
            return;
        }
        if (!committing.isDone()) {
            return;
        }
        try {
            committing.join();
        } catch (CompletionException e) {
            throw new IllegalStateException("the end of the undo journal cannot be written: "
                    + (e.getCause() != null ? e.getCause().getMessage() : e.getMessage()), e);
        }
        finish();
    }

    private void finish() {
        unknownBlocks.forEach((text, count) -> skipped.add("the block " + text + " is unknown to this server: " + count
                + " place(s) left as they were"));
        state = State.DONE;
        phase = Phase.ENDED;
        service.ended(id, holds);
        result.complete(new StructureResult(placed, replaced, entities, skipped));
        post(State.DONE);
    }

    private void fail(RuntimeException cause) {
        if (phase == Phase.ENDED || phase == Phase.ROLLING_BACK) {
            if (phase == Phase.ROLLING_BACK) {
                EriniumSpace.LOGGER.error("The undo of the job {} failed: {}", id, cause.toString(), cause);
                abandon("the undo failed (" + cause + "): the journal is kept, it is undone at the next start");
            }
            return;
        }
        String message = cause.getMessage() != null ? cause.getMessage() : cause.toString();
        if (!(cause instanceof SpaceRefusedException)) {
            EriniumSpace.LOGGER.warn("The job {} ({}) failed: {}", id, spec.kind(), message);
        }
        beginRollback(State.FAILED, message);
        rollbackNow();
    }

    /** Commence le retour arrière sans attendre le prochain tick ; ce qui ne peut pas être fini maintenant l'est ensuite. */
    private void rollbackNow() {
        if (phase != Phase.ROLLING_BACK) {
            return;
        }
        try {
            rollback();
        } catch (RuntimeException again) {
            EriniumSpace.LOGGER.error("The undo of the job {} failed: {}", id, again.toString(), again);
            abandon("the undo failed (" + again + "): the journal is kept, it is undone at the next start");
        }
    }

    private void beginRollback(State outcome, @Nullable String why) {
        if (phase == Phase.ENDED || phase == Phase.ROLLING_BACK) {
            return;
        }
        finalState = outcome;
        if (why != null && failure == null) {
            failure = why;
        }
        state = State.ROLLING_BACK;
        phase = Phase.ROLLING_BACK;
    }

    private void rollback() {
        // Le lot en route vers le disque n'a jamais été écrit dans le monde ; on attend son écriture pour que le fichier ne
        // soit pas recréé après avoir été supprimé.
        if (pending != null) {
            if (!pending.written().isDone()) {
                return;
            }
            pending = null;
        }
        if (committing != null && !committing.isDone()) {
            return;
        }
        if (undo == null) {
            List<UndoJournal.Batch> reversed = new ArrayList<>(done);
            Collections.reverse(reversed);
            List<Id> dimensions = new ArrayList<>();
            List<Box> boxes = new ArrayList<>();
            dimensions.add(spec.dimension());
            boxes.add(spec.target());
            if (spec.source() != null) {
                dimensions.add(spec.sourceDimension());
                boxes.add(spec.source());
            }
            undo = new Undo(service, dimensions, boxes, reversed);
        }
        long deadline = System.nanoTime() + service.share();
        boolean finished = undo.step(deadline);
        if (!finished) {
            if (undo.blockedTicks() > UNLOADED_TICKS) {
                abandon("the world could not be reached for " + UNLOADED_TICKS + " ticks: the journal is kept, the job is "
                        + "undone at the next start");
            }
            return;
        }
        if (journaled) {
            try {
                if (undo.problems().isEmpty()) {
                    Files.deleteIfExists(file);
                } else {
                    Files.move(file, file.resolveSibling(file.getFileName() + ".incomplete"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                EriniumSpace.LOGGER.warn("Space plans: cannot delete the journal {}: {}", file, e.toString());
            }
        }
        skipped.addAll(undo.problems());
        undone();
    }

    /** Tout est défait : l'état final est celui de la demande (échoué ou annulé). */
    private void undone() {
        state = finalState;
        phase = Phase.ENDED;
        service.ended(id, holds);
        if (finalState == State.CANCELLED) {
            state = State.CANCELLED;
            result.cancel(false);
        } else {
            result.completeExceptionally(new IllegalStateException(failure, null));
        }
        post(state);
    }

    /** Le retour arrière ne peut pas se faire maintenant : le journal reste, le démarrage suivant le fera. */
    private void abandon(String why) {
        failure = (failure == null ? "" : failure + "; ") + why;
        state = State.FAILED;
        phase = Phase.ENDED;
        service.ended(id, holds);
        result.completeExceptionally(new IllegalStateException(failure));
        post(State.FAILED);
    }

    private void post(State outcome) {
        try {
            MinecraftForge.EVENT_BUS.post(new StructureEndEvent(this, kind(), spec.dimension(), spec.target(), outcome));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("A listener of StructureEndEvent failed", e);
        }
    }

    private void note(String text) {
        skipped.add(text);
    }

    @Override
    public String toString() {
        return spec.kind() + " " + id + " (" + state + ")";
    }
}
