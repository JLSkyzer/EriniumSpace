package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.structures.StructureBlock;
import fr.eriniumgroup.space.api.structures.StructureEndEvent;
import fr.eriniumgroup.space.api.structures.StructureEvent;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureProcessor;
import fr.eriniumgroup.space.api.structures.StructureProgressEvent;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.Mirror;
import fr.eriniumgroup.space.core.blueprint.Transform;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.BatchSizer;
import fr.eriniumgroup.space.core.structures.Pacing;
import fr.eriniumgroup.space.core.structures.UndoJournal;
import fr.eriniumgroup.space.server.BlockGuard;
import fr.eriniumgroup.space.server.Failures;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;

/**
 * Une pose ou un déplacement en cours. Chaque tick : le lot déjà préparé est écrit dans le monde (son journal est alors
 * sur le disque), le suivant est préparé (ce qu'il va écraser est lu, puis ajouté au journal et forcé jusqu'au disque hors du
 * fil du serveur). Voir {@code StructureService} pour ce que cela garantit.
 *
 * <p>Un déplacement lit d'abord les blocs de la source dans un plan et les pose à la cible ; puis il <b>transfère</b> les
 * entités (chacune est reprise, vivante, au moment de son tour : copiée à la cible et retirée de la source dans le même pas,
 * de sorte qu'une entité prise entre-temps n'est jamais copiée) ; enfin il efface les blocs de la source.
 *
 * <p>À sa fin, le journal n'est pas supprimé : il reste, défaisable, jusqu'à ce que chaque monde de ses zones ait été
 * sauvegardé ({@code StructureServiceImpl#awaitSave}).
 */
public final class PlacementJob implements StructureJob<StructureResult>, Work {
    private static final int ENTITIES_PER_BATCH = 16;
    private static final int MIN_BATCH = 8;
    private static final int FIRST_BATCH = 64;
    /** Le plus d'octets de données de blocs qu'une tranche prend (celles qu'elle remplace et celles qu'elle pose), au moins une place. */
    private static final long MAX_BATCH_DATA = 4L << 20;

    private enum Phase {
        CHECKING, READING, BLOCKS, ENTITIES, TRANSFER, ERASING, UPDATING, COMMITTING, ROLLING_BACK, ENDED
    }

    /** Un lot : ce qu'il va écraser est au journal (en route vers le disque), de quoi l'écrire dans le monde. */
    private record Item(List<UndoJournal.Entry> entries, Id dimension, Consumer<ServerLevel> apply, int positions,
            CompletableFuture<Void> written) {
    }

    /** Ce que le service donne à un travail. */
    record Spec(UndoJournal.Kind kind, Id dimension, Box target, @Nullable Id sourceDimension, @Nullable Box source,
            @Nullable Blueprint plan, Transform transform, int[] origin, boolean replace, int pace, @Nullable UUID owner,
            Options options) {
        /** Le même sans le plan ni ce qui vient du mod : un travail fini n'a plus à les tenir. */
        Spec withoutPlan() {
            return new Spec(kind, dimension, target, sourceDimension, source, null, transform, origin, replace, pace, owner,
                    new Options(null, false, null));
        }
    }

    /**
     * Ce que la demande ajoute.
     *
     * @param processor le traitement d'un mod, ou {@code null}
     * @param update    mettre à jour les voisins une fois tout écrit
     * @param check     ce qui reste à vérifier une fois les chunks chargés, ou {@code null} s'ils l'étaient à la demande
     */
    record Options(@Nullable StructureProcessor processor, boolean update, @Nullable Runnable check) {
    }

    private final StructureServiceImpl service;
    private final UUID id = UUID.randomUUID();
    private Spec spec;
    private final Path file;
    private final List<UUID> holds = new ArrayList<>();
    private final List<Notice> skipped = new ArrayList<>();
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
    @Nullable
    private List<UUID> toTransfer;
    private BlockState[] palette = new BlockState[0];
    private short[] cells = new short[0];
    private long volume;
    private int sizeX;
    private int sizeZ;
    private long cursor;
    private int updateBatch;
    private int updateCell;
    /** Les places de la source d'un déplacement que le traitement d'un mod laisse où elles sont. */
    private final BitSet leftBehind = new BitSet();
    /** Les identités données aux porteurs de laisses, par numéro du plan. */
    private final Map<Integer, UUID> holderIds = new HashMap<>();
    /** Les numéros des porteurs d'un déplacement, fixés quand le transfert commence. */
    private Map<UUID, Integer> holders = Map.of();
    private int dataAt;
    private int entityAt;
    private int transferAt;
    private int riders;
    private State state = State.QUEUED;
    private Phase phase;
    private State finalState = State.FAILED;
    @Nullable
    private Notice failure;
    @Nullable
    private Item pending;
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
            this.reader = new ZoneReader(source, null, false, true, readerBuilder, this::note);
        } else {
            this.phase = Phase.BLOCKS;
            enter(spec.plan());
        }
        if (spec.options().check() != null) {
            this.phase = Phase.CHECKING;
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
            case CHECKING -> 0;
            case READING -> 0.2 * reader.progress();
            case BLOCKS -> base() + share() * 0.9 * cursor / Math.max(1, volume);
            case ENTITIES, TRANSFER -> base() + share() * 0.9;
            case ERASING -> 0.6 + 0.35 * eraseProgress();
            case UPDATING, COMMITTING -> 0.97;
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
    public Optional<Notice> failure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public List<Notice> notes() {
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
        if (phase == Phase.ENDED || phase == Phase.ROLLING_BACK || phase == Phase.UPDATING
                || phase == Phase.COMMITTING) {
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
                case CHECKING -> check();
                case READING -> read();
                case BLOCKS, ENTITIES, TRANSFER, ERASING -> write();
                case UPDATING -> update();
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
            throw new Failures.Known(Notice.of("job.world_gone", "the world %1$s is gone", dimension));
        }
        return level;
    }

    /** Vrai si les chunks de la zone sont là ; sinon compte le retard et échoue passé la limite. */
    private boolean ready(ServerLevel level, Box zone, boolean withEntities) {
        if (Undo.ready(level, zone, withEntities)) {
            waiting = 0;
            return true;
        }
        int most = SpaceConfig.STRUCTURES_CHUNK_WAIT_TICKS.get();
        if (++waiting > most) {
            throw new Failures.Known(Notice.of("job.chunks_not_loaded", "the chunks of the zone were not loaded for %1$s ticks",
                    most));
        }
        return false;
    }

    // Vérifier ce qui demandait des chunks chargés

    private void check() {
        if (spec.source() != null && !ready(require(spec.sourceDimension()), spec.source(), true)) {
            return;
        }
        if (!ready(require(spec.dimension()), spec.target(), true)) {
            return;
        }
        spec.options().check().run();
        phase = spec.kind() == UndoJournal.Kind.MOVE ? Phase.READING : Phase.BLOCKS;
    }

    // Mettre à jour les voisins

    /** Comme après une structure de Minecraft : la forme de chaque bloc écrit suit ses voisins, puis eux sont prévenus. */
    private void update() {
        long deadline = System.nanoTime() + service.share();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (updateBatch < done.size()) {
            UndoJournal.Batch batch = done.get(updateBatch);
            boolean source = batch.zone() != 0;
            ServerLevel level = require(source ? spec.sourceDimension() : spec.dimension());
            if (!ready(level, source ? spec.source() : spec.target(), false)) {
                return;
            }
            while (updateCell < batch.cells().size()) {
                UndoJournal.Cell cell = batch.cells().get(updateCell++);
                pos.set(cell.x(), cell.y(), cell.z());
                BlockGuard.trusted(() -> settle(level, pos.immutable()));
                if ((updateCell & 31) == 0 && System.nanoTime() >= deadline) {
                    return;
                }
            }
            updateBatch++;
            updateCell = 0;
        }
        phase = Phase.COMMITTING;
    }

    private static void settle(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockState shaped = Block.updateFromNeighbourShapes(state, level, pos);
        if (shaped != state) {
            level.setBlock(pos, shaped, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        level.blockUpdated(pos, shaped.getBlock());
    }

    // Lire la source d'un déplacement

    private void read() {
        ServerLevel level = require(spec.sourceDimension());
        if (!ready(level, spec.source(), true)) {
            return;
        }
        long deadline = System.nanoTime() + service.share();
        if (reader.readBlocks(level, deadline)) {
            // Les entités ne sont pas lues ici : elles sont transférées une à une, vivantes, plus tard. Ce passage vérifie
            // seulement qu'aucun engin n'est entré dans la zone.
            reader.takeEntities(level);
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
        // Un transfert touche les deux zones dans le même pas.
        if (phase == Phase.TRANSFER && !ready(require(spec.dimension()), spec.target(), true)) {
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
                throw new Failures.Known(Notice.of("job.journal_unwritable", "the undo journal cannot be written: %1$s",
                        e.getCause() != null ? e.getCause().getMessage() : e.getMessage()), e);
            }
            Item item = pending;
            pending = null;
            // La tranche est comptée <b>avant</b> d'être écrite : si l'écriture lève à mi-chemin, ce qu'elle a déjà fait est
            // défait avec le reste (le retour arrière est sans effet sur ce qui n'a pas été écrit).
            for (UndoJournal.Entry entry : item.entries()) {
                if (entry instanceof UndoJournal.Batch batch) {
                    done.add(batch);
                }
            }
            item.apply().accept(require(item.dimension()));
            appliedNow = item.positions();
            batches++;
            maxBatch = Math.max(maxBatch, appliedNow);
            if (progressCancelled()) {
                return;
            }
        }
        int preparedNow = 0;
        long budget = service.share();
        while (pending == null && phase != Phase.UPDATING && phase != Phase.COMMITTING && phase != Phase.ROLLING_BACK
                && phase != Phase.ENDED) {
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
                failure = Notice.of("job.cancelled_at", "a listener cancelled the job at %1$s%%",
                        (int) (progress() * 100));
                beginRollback(State.FAILED, failure);
                return true;
            }
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("A listener of StructureProgressEvent failed: the job is undone", e);
            failure = Notice.of("job.listener_failed",
                    "a listener of StructureProgressEvent failed (%1$s): the job is undone", e);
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
                    phase = spec.kind() == UndoJournal.Kind.MOVE ? Phase.TRANSFER : Phase.ENTITIES;
                    entityAt = 0;
                    transferAt = 0;
                }
                return null;
            }
            case ENTITIES -> {
                Item item = prepareEntities(level, Math.min(want, ENTITIES_PER_BATCH));
                if (item != null) {
                    return item;
                }
                if (entityAt >= plan.entities().size()) {
                    startCommit();
                }
                return null;
            }
            case TRANSFER -> {
                if (toTransfer == null) {
                    toTransfer = listTransferable(level);
                }
                Item item = prepareTransfer(level, Math.min(want, ENTITIES_PER_BATCH));
                if (item != null) {
                    return item;
                }
                if (transferAt >= toTransfer.size()) {
                    phase = Phase.ERASING;
                    cursor = 0;
                    if (riders > 0) {
                        skipped.add(Notice.of("job.riders_set_down",
                                "%1$s player(s) riding an entity of the zone were set down where they stood: a player is "
                                        + "never moved", riders));
                    }
                    return journalOnly(new UndoJournal.PhaseDone(0));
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
        long carried = 0;
        int newPlaced = 0;
        int newReplaced = 0;
        List<fr.eriniumgroup.space.core.blueprint.BlockData> blockData = plan.blockData();
        int[] origin = spec.origin();
        Transform transform = spec.transform();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (cursor < volume && originals.size() < want && scanned < scanLimit && carried < MAX_BATCH_DATA) {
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
            if (spec.options().processor() != null) {
                CompoundTag given = newData == null ? null : Nbts.tag(newData);
                Optional<StructureBlock> kept = ProcessorFailure.guard(spec.options().processor(), pos.immutable(),
                        new StructureBlock(rotated, given));
                if (kept.isEmpty()) {
                    if (spec.kind() == UndoJournal.Kind.MOVE) {
                        leftBehind.set(index);
                    }
                    continue;
                }
                rotated = kept.get().state();
                air = rotated.isAir();
                CompoundTag data2 = rotated.hasBlockEntity() ? kept.get().data() : null;
                newData = data2 == null ? null : Nbts.bytes(data2);
            }
            if (!air) {
                newPlaced++;
            }
            if (!old.isAir()) {
                newReplaced++;
            }
            if (old == rotated && newData == null && !rotated.hasBlockEntity()) {
                continue;
            }
            byte[] was = Cells.dataOf(level, pos, old);
            carried += (was == null ? 0 : was.length) + (newData == null ? 0 : newData.length);
            originals.add(new UndoJournal.Cell(pos.getX(), pos.getY(), pos.getZ(), name(old), was));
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

    /**
     * Crée l'entité de ce plan à cette place du plan (hors de la zone d'arrivée : elle est tournée et retournée ici), ou
     * {@code null} si ce serveur ne sait pas la créer. Refait sa laisse.
     */
    @Nullable
    private Entity make(ServerLevel level, CompoundTag tag, double relX, double relY, double relZ) {
        Transform transform = spec.transform();
        int[] origin = spec.origin();
        Leashes.decode(tag, at -> {
            int[] knot = transform.apply(plan, at[0], at[1], at[2]);
            return new BlockPos(origin[0] + knot[0], origin[1] + knot[1], origin[2] + knot[2]);
        }, number -> holderIds.computeIfAbsent(number, key -> UUID.randomUUID()), this::note);
        double[] moved = transform.apply(plan, relX, relY, relZ);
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
            return null;
        }
        // Le retournement d'abord, la rotation ensuite, comme pour les blocs ; la direction d'un cadre ou d'un tableau
        // tourne avec eux.
        float yaw = entity.getYRot();
        float mirrored = entity.mirror(mirror(transform));
        float turned = entity.rotate(rotation(transform));
        entity.moveTo(x, y, z, turned + (mirrored - yaw), entity.getXRot());
        return entity;
    }

    private Item prepareEntities(ServerLevel level, int want) {
        List<Entity> fresh = new ArrayList<>();
        List<UUID> created = new ArrayList<>();
        var all = plan.entities();
        while (entityAt < all.size() && fresh.size() < want) {
            var data = all.get(entityAt++);
            CompoundTag tag;
            try {
                tag = Nbts.tag(data.nbt());
            } catch (IllegalArgumentException e) {
                skipped.add(Notice.of("job.plan_entity_unreadable", "an entity of the plan cannot be read (%1$s): not placed",
                        e.getMessage()));
                continue;
            }
            if (spec.options().processor() != null) {
                Optional<CompoundTag> kept = ProcessorFailure.guard(spec.options().processor(), tag);
                if (kept.isEmpty()) {
                    continue;
                }
                tag = kept.get();
            }
            Entity entity = make(level, tag, data.x(), data.y(), data.z());
            if (entity == null) {
                skipped.add(Notice.of("job.entity_unknown",
                        "an entity of type %1$s is unknown to this server or cannot be created: not placed",
                        tag.getString("id")));
                continue;
            }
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
                    skipped.add(Notice.of("job.entity_not_added", "an entity of type %1$s could not be added: not placed",
                            EntityType.getKey(entity.getType())));
                }
            }
        });
    }

    /**
     * Les entités de la zone source au moment où le transfert commence : celles que le déplacement emporte. Chacune est reprise
     * vivante à son tour, et ignorée si elle a disparu ou bougé hors de la zone d'ici là.
     */
    private List<UUID> listTransferable(ServerLevel source) {
        Box zone = spec.source();
        int max = SpaceConfig.STRUCTURES_MAX_ENTITIES.get();
        List<UUID> found = new ArrayList<>();
        int players = 0;
        for (Entity entity : source.getEntities((Entity) null, StructureServiceImpl.aabb(zone), candidate -> true)) {
            if (entity instanceof Player) {
                players++;
            } else if (!entity.isRemoved() && !entity.isPassenger() && StructureServiceImpl.inside(zone, null, entity)) {
                if (found.size() >= max) {
                    throw new Failures.Known(Notice.of("job.too_many_entities",
                            "more than %1$s entities in the zone (structures.maxEntities)", max));
                }
                found.add(entity.getUUID());
            }
        }
        if (players > 0) {
            skipped.add(Notice.of("job.players_not_moved", "%1$s player(s) in the zone are never moved", players));
        }
        Map<UUID, Entity> all = new LinkedHashMap<>();
        found.forEach(uuid -> all.put(uuid, source.getEntity(uuid)));
        holders = Leashes.holders(List.copyOf(all.values()));
        // Qui est tenu part avant qui le tient : l'inverse ferait tomber la laisse entre deux tranches.
        found.sort(Comparator.comparingInt((UUID uuid) -> Leashes.depth(all.get(uuid), all)).reversed());
        return found;
    }

    /**
     * Prend des entités de la source, vivantes, et prépare leur copie à la cible ; l'écriture ajoute la copie et retire
     * l'original <b>dans le même pas</b>. Une entité qui a disparu entre-temps (un joueur l'a prise, un monstre est mort) n'est
     * pas copiée. Les joueurs qui chevauchent une entité emportée sont posés à terre : un joueur n'est jamais déplacé ni retiré.
     * Limite : un tick sépare l'instantané du journal de l'écriture ; ce qu'une entité fait pendant ce tick n'est pas repris.
     */
    private Item prepareTransfer(ServerLevel source, int want) {
        Box zone = spec.source();
        ServerLevel target = require(spec.dimension());
        List<byte[]> removed = new ArrayList<>();
        List<UUID> victims = new ArrayList<>();
        List<Entity> copies = new ArrayList<>();
        List<UUID> created = new ArrayList<>();
        while (transferAt < toTransfer.size() && victims.size() < want) {
            UUID uuid = toTransfer.get(transferAt++);
            Entity entity = source.getEntity(uuid);
            if (entity == null || entity.isRemoved() || entity.isPassenger() || entity instanceof Player
                    || !StructureServiceImpl.inside(zone, null, entity)) {
                continue;
            }
            String type = String.valueOf(EntityType.getKey(entity.getType()));
            CompoundTag tag = new CompoundTag();
            if (!entity.save(tag)) {
                skipped.add(Notice.of("job.entity_unsaved_left", "the entity %1$s does not save: left where it is", type));
                continue;
            }
            byte[] original = Nbts.bytes(tag);
            if (original.length > SpaceConfig.STRUCTURES_MAX_DATA_BYTES.get()) {
                skipped.add(Notice.of("job.entity_too_big_left",
                        "the entity %1$s is %2$s bytes, over the %3$s a journal can keep: left where it is", type,
                        original.length, SpaceConfig.STRUCTURES_MAX_DATA_BYTES.get()));
                continue;
            }
            CompoundTag fresh = tag.copy();
            Leashes.encode(fresh, zone, holders, true, spec.dimension().equals(spec.sourceDimension()), this::note);
            Nbts.forgetIdentity(fresh);
            if (spec.options().processor() != null) {
                Optional<CompoundTag> kept = ProcessorFailure.guard(spec.options().processor(), fresh);
                if (kept.isEmpty()) {
                    continue;
                }
                fresh = kept.get();
            }
            Entity copy = make(target, fresh, clamp(entity.getX() - zone.minX(), plan.sizeX()),
                    clamp(entity.getY() - zone.minY(), plan.sizeY()), clamp(entity.getZ() - zone.minZ(), plan.sizeZ()));
            if (copy == null) {
                skipped.add(Notice.of("job.entity_unknown_left",
                        "an entity of type %1$s is unknown to this server or cannot be created: left where it is", type));
                continue;
            }
            removed.add(original);
            victims.add(uuid);
            copies.add(copy);
            copy.getSelfAndPassengers().forEach(each -> created.add(each.getUUID()));
        }
        if (victims.isEmpty()) {
            return null;
        }
        // Deux enregistrements dans un seul ajout : ce qui sera créé dans le monde de la cible, ce qui sera retiré de celui de la
        // source.
        List<UndoJournal.Entry> entries = List.of(new UndoJournal.Batch(0, List.of(), created, List.of()),
                new UndoJournal.Batch(1, List.of(), List.of(), removed));
        return journaled(entries, spec.dimension(), victims.size(), ignored -> {
            ServerLevel from = require(spec.sourceDimension());
            ServerLevel to = require(spec.dimension());
            for (int i = 0; i < victims.size(); i++) {
                Entity live = from.getEntity(victims.get(i));
                if (live == null || live.isRemoved()) {
                    continue;
                }
                if (!to.tryAddFreshEntityWithPassengers(copies.get(i))) {
                    skipped.add(Notice.of("job.entity_not_added_left",
                            "an entity of type %1$s could not be added: left where it is",
                            EntityType.getKey(live.getType())));
                    continue;
                }
                entities++;
                for (Entity each : live.getSelfAndPassengers().toList()) {
                    if (each instanceof Player player) {
                        player.stopRiding();
                        riders++;
                    }
                }
                for (Entity each : live.getSelfAndPassengers().toList()) {
                    if (!(each instanceof Player)) {
                        each.discard();
                    }
                }
            }
        });
    }

    private static double clamp(double value, int size) {
        return Math.max(0, Math.min(size, value));
    }

    private Item prepareErase(ServerLevel level, int want) {
        Box source = spec.source();
        int width = source.maxX() - source.minX() + 1;
        int depth = source.maxZ() - source.minZ() + 1;
        long total = sourceVolume();
        List<UndoJournal.Cell> originals = new ArrayList<>();
        int scanLimit = Math.max(256, want * 4);
        int scanned = 0;
        long carried = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (cursor < total && originals.size() < want && scanned < scanLimit && carried < MAX_BATCH_DATA) {
            long index = cursor++;
            scanned++;
            if (leftBehind.get((int) index)) {
                continue;
            }
            int x = (int) (index % width);
            int z = (int) (index / width % depth);
            int y = (int) (index / ((long) width * depth));
            pos.set(source.minX() + x, source.minY() + y, source.minZ() + z);
            BlockState old = level.getBlockState(pos);
            if (old.isAir() && !old.hasBlockEntity()) {
                continue;
            }
            byte[] was = Cells.dataOf(level, pos, old);
            carried += was == null ? 0 : was.length;
            originals.add(new UndoJournal.Cell(pos.getX(), pos.getY(), pos.getZ(), name(old), was));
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

    private Item journaled(UndoJournal.Entry entry, Id dimension, int positions, Consumer<ServerLevel> apply) {
        return journaled(List.of(entry), dimension, positions, apply);
    }

    /** Ajoute le lot au journal, hors du fil du serveur, et le garde pour l'écrire quand le disque aura répondu. */
    private Item journaled(List<UndoJournal.Entry> entries, Id dimension, int positions, Consumer<ServerLevel> apply) {
        boolean first = !journaled;
        journaled = true;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        if (first) {
            out.writeBytes(UndoJournal.prefix(header()));
        }
        for (UndoJournal.Entry entry : entries) {
            out.writeBytes(UndoJournal.frame(entry));
        }
        byte[] bytes = out.toByteArray();
        journalBytes += bytes.length;
        CompletableFuture<Void> written = service.async(() -> {
            try {
                UndoJournal.append(file, bytes);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return null;
        });
        return new Item(entries, dimension, apply, positions, written);
    }

    private UndoJournal.Header header() {
        List<UndoJournal.Zone> zones = new ArrayList<>();
        zones.add(new UndoJournal.Zone(spec.dimension().toString(), spec.target()));
        if (spec.source() != null) {
            zones.add(new UndoJournal.Zone(spec.sourceDimension().toString(), spec.source()));
        }
        return new UndoJournal.Header(id, spec.kind(), System.currentTimeMillis() / 1000.0, zones);
    }

    /** Les mondes de ses zones, sans doublon. */
    private List<Id> dimensions() {
        List<Id> all = new ArrayList<>();
        all.add(spec.dimension());
        if (spec.sourceDimension() != null && !all.contains(spec.sourceDimension())) {
            all.add(spec.sourceDimension());
        }
        return all;
    }

    // La fin

    private void startCommit() {
        phase = spec.options().update() ? Phase.UPDATING : Phase.COMMITTING;
    }

    /**
     * Tout est écrit dans le monde. Le travail est fini, sa zone rendue, ses chunks relâchés ; mais son journal reste, défaisable,
     * jusqu'à ce que chaque monde de ses zones ait été sauvegardé : avant, un arrêt brutal pourrait laisser sur le disque une part
     * de ce que le travail a écrit et pas l'autre (la source vidée, la cible pas encore écrite), et seul le journal sait le défaire.
     */
    private void commit() {
        finish();
    }

    private void finish() {
        unknownBlocks.forEach((text, count) -> skipped.add(Notice.of("job.block_unknown",
                "the block %1$s is unknown to this server: %2$s place(s) left as they were", text, count)));
        state = State.DONE;
        phase = Phase.ENDED;
        service.ended(id, holds);
        if (journaled) {
            service.awaitSave(id, file, dimensions(), StructureServiceImpl.Settle.COMMIT);
        }
        result.complete(new StructureResult(placed, replaced, entities, skipped));
        release();
        post(State.DONE);
    }

    private void fail(RuntimeException cause) {
        if (phase == Phase.ENDED || phase == Phase.ROLLING_BACK) {
            if (phase == Phase.ROLLING_BACK) {
                EriniumSpace.LOGGER.error("The undo of the job {} failed: {}", id, cause.toString(), cause);
                abandon(Notice.of("job.undo_failed",
                        "the undo failed (%1$s): the journal is kept, the zone stays locked, it is undone again", cause));
            }
            return;
        }
        Notice message = Failures.notice(cause);
        if (!(cause instanceof SpaceRefusedException)) {
            EriniumSpace.LOGGER.warn("The job {} ({}) failed: {}", id, spec.kind(), message.text());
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
            abandon(Notice.of("job.undo_failed",
                    "the undo failed (%1$s): the journal is kept, the zone stays locked, it is undone again", again));
        }
    }

    private void beginRollback(State outcome, @Nullable Notice why) {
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
            int most = SpaceConfig.STRUCTURES_CHUNK_WAIT_TICKS.get();
            if (undo.blockedTicks() > most) {
                abandon(Notice.of("job.world_unreachable",
                        "the world could not be reached for %1$s ticks: the journal is kept, the zone stays locked, the job "
                                + "is undone as soon as it can be", most));
            }
            return;
        }
        skipped.addAll(undo.problems());
        undone();
    }

    /** Tout est défait : l'état final est celui de la demande (échoué ou annulé). */
    private void undone() {
        state = finalState;
        phase = Phase.ENDED;
        service.ended(id, holds);
        // Défait en mémoire : le journal reste jusqu'à la sauvegarde des mondes, pour qu'un arrêt brutal rejoue le retour arrière.
        if (journaled) {
            service.awaitSave(id, file, dimensions(), undo != null && !undo.problems().isEmpty()
                    ? StructureServiceImpl.Settle.KEEP_INCOMPLETE : StructureServiceImpl.Settle.DELETE);
        }
        if (finalState == State.CANCELLED) {
            state = State.CANCELLED;
            result.cancel(false);
        } else {
            result.completeExceptionally(new IllegalStateException(failure == null ? null : failure.text()));
        }
        release();
        post(state);
    }

    /**
     * Le retour arrière ne peut pas se faire maintenant : le journal reste, <b>la zone reste verrouillée</b> (elle n'est pas
     * remise comme elle était), et une reprise, avec la même identité, le défait dès que c'est possible. Si le travail n'a rien
     * écrit, il n'y a rien à reprendre et la zone est rendue.
     */
    private void abandon(Notice why) {
        failure = failure == null ? why : Notice.all(List.of(failure, why));
        state = State.FAILED;
        phase = Phase.ENDED;
        if (journaled) {
            service.handOver(id, file, holds);
        } else {
            service.ended(id, holds);
        }
        result.completeExceptionally(new IllegalStateException(failure.text()));
        release();
        post(State.FAILED);
    }

    /** Un travail fini est gardé pour qu'on l'interroge : il ne garde plus ce qui lui a servi à écrire. */
    private void release() {
        plan = null;
        cells = new short[0];
        palette = new BlockState[0];
        reader = null;
        readerBuilder = null;
        toTransfer = null;
        pending = null;
        undo = null;
        done.clear();
        names.clear();
        spec = spec.withoutPlan();
    }

    private void post(State outcome) {
        try {
            MinecraftForge.EVENT_BUS.post(new StructureEndEvent(this, kind(), spec.dimension(), spec.target(), outcome));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("A listener of StructureEndEvent failed", e);
        }
    }

    private void note(Notice text) {
        skipped.add(text);
    }

    @Override
    public String toString() {
        return spec.kind() + " " + id + " (" + state + ")";
    }
}
