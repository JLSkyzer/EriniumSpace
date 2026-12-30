package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.structures.BlueprintInfo;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureProcessor;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.BlueprintCodec;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.BlueprintEntry;
import fr.eriniumgroup.space.server.Failures;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;

/**
 * Une capture en cours : lit la zone un peu à chaque tick (dans {@code structures.nanosPerTick}), prend les entités d'un
 * coup, puis écrit le fichier hors du fil du serveur. La zone est verrouillée et ses chunks tenus pendant ce temps.
 */
final class CaptureJob implements StructureJob<BlueprintInfo>, Work {
    private static final int MAX_NOTES = 100;
    private static final int CLOCK_CHECK = 64;

    private enum Phase {
        READING, ENTITIES, WRITING, ENDED
    }

    /** Ce que le fil d'écriture rend. */
    private record Written(Blueprint plan, long bytes) {
    }

    private final StructureServiceImpl service;
    private final UUID id = UUID.randomUUID();
    private final Id blueprint;
    private final Id dimension;
    private final Box zone;
    private final boolean withEntities;
    private final Blueprint.Builder builder;
    private final ZoneReader reader;
    private final UUID hold;
    private final List<Notice> notes = new ArrayList<>();
    private final CompletableFuture<BlueprintInfo> result = new CompletableFuture<>();
    private State state = State.QUEUED;
    private Phase phase = Phase.READING;
    private int unloadedTicks;
    private int moreNotes;
    @Nullable
    private Notice failure;
    @Nullable
    private CompletableFuture<Written> written;

    CaptureJob(StructureServiceImpl service, Id blueprint, Id dimension, Box zone, @Nullable List<Box> mask,
            boolean withEntities, @Nullable StructureProcessor processor, Blueprint.Builder builder, UUID hold) {
        this.service = service;
        this.blueprint = blueprint;
        this.dimension = dimension;
        this.zone = zone;
        this.builder = builder;
        this.withEntities = withEntities;
        this.reader = new ZoneReader(zone, mask, withEntities, false, builder, this::note);
        reader.processor(processor);
        this.hold = hold;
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
            case READING -> 0.9 * reader.progress();
            case ENTITIES -> 0.9;
            case WRITING -> 0.95;
            case ENDED -> state == State.DONE ? 1.0 : 0.9 * reader.progress();
        };
    }

    @Override
    public Optional<Notice> failure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public List<Notice> notes() {
        service.onServerThread();
        if (moreNotes == 0) {
            return List.copyOf(notes);
        }
        List<Notice> all = new ArrayList<>(notes);
        all.add(Notice.of("job.more_notes", "… and %1$s more", moreNotes));
        return List.copyOf(all);
    }

    @Override
    public CompletableFuture<BlueprintInfo> result() {
        return result;
    }

    @Override
    public void cancel() {
        service.onServerThread();
        if (phase == Phase.ENDED || phase == Phase.WRITING) {
            return;
        }
        state = State.CANCELLED;
        end();
        result.cancel(false);
    }

    // Pour le service

    Id blueprint() {
        return blueprint;
    }

    @Override
    public boolean ended() {
        return phase == Phase.ENDED;
    }

    @Override
    public StructureJob<?> job() {
        return this;
    }

    /** Vrai tant que le travail peut encore écrire le fichier de ce plan. */
    boolean writing() {
        return phase != Phase.ENDED;
    }

    /** Une part du travail, dans le tick du serveur. */
    @Override
    public void step() {
        if (phase == Phase.ENDED) {
            return;
        }
        try {
            if (state == State.QUEUED) {
                state = State.RUNNING;
            }
            switch (phase) {
                case READING -> read();
                case ENTITIES -> entities();
                case WRITING -> finishWriting();
                default -> {
                }
            }
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private ServerLevel level() {
        ServerLevel level = service.level(dimension);
        if (level == null) {
            throw new Failures.Known(Notice.of("job.world_gone", "the world %1$s is gone", dimension));
        }
        return level;
    }

    /** Vrai si les chunks sont là ; sinon compte l'attente et échoue passé {@code structures.chunkWaitTicks}. */
    private boolean chunksLoaded(ServerLevel level) {
        if (Undo.ready(level, zone, withEntities)) {
            unloadedTicks = 0;
            return true;
        }
        int most = SpaceConfig.STRUCTURES_CHUNK_WAIT_TICKS.get();
        if (++unloadedTicks > most) {
            throw new Failures.Known(Notice.of("job.chunks_not_loaded", "the chunks of the zone were not loaded for %1$s ticks",
                    most));
        }
        return false;
    }

    // Les blocs

    private void read() {
        ServerLevel level = level();
        if (!chunksLoaded(level)) {
            return;
        }
        long deadline = System.nanoTime() + service.share();
        if (reader.readBlocks(level, deadline)) {
            phase = Phase.ENTITIES;
        }
    }

    // Les entités

    private void entities() {
        ServerLevel level = level();
        if (!chunksLoaded(level)) {
            return;
        }
        reader.takeEntities(level);
        startWriting();
    }

    private void note(Notice text) {
        if (notes.size() < MAX_NOTES) {
            notes.add(text);
        } else {
            moreNotes++;
        }
    }

    // Le fichier

    private void startWriting() {
        Blueprint plan = builder.build();
        long limit = SpaceConfig.STRUCTURES_MAX_FILE_BYTES.get();
        Id name = blueprint;
        phase = Phase.WRITING;
        written = service.async(() -> {
            byte[] file = BlueprintCodec.write(plan);
            if (file.length > limit) {
                throw new Failures.Known(Notice.of("job.plan_too_big",
                        "the plan would be %1$s bytes, structures.maxFileBytes is %2$s", file.length, limit));
            }
            service.write(name, file);
            return new Written(plan, file.length);
        });
    }

    private void finishWriting() {
        if (written == null || !written.isDone()) {
            return;
        }
        Written done;
        try {
            done = written.join();
        } catch (CompletionException e) {
            throw e.getCause() instanceof RuntimeException cause ? cause : e;
        }
        BlueprintEntry entry = BlueprintEntry.of(blueprint, done.plan(), done.bytes(), System.currentTimeMillis() / 1000.0);
        service.record(entry);
        state = State.DONE;
        end();
        result.complete(StructureServiceImpl.info(entry));
    }

    // La fin

    private void fail(RuntimeException cause) {
        failure = Failures.notice(cause);
        state = State.FAILED;
        if (!(cause instanceof SpaceRefusedException)) {
            EriniumSpace.LOGGER.warn("The capture {} of {} failed: {}", id, blueprint, failure);
        }
        end();
        result.completeExceptionally(new IllegalStateException(failure.text(), cause));
    }

    private void end() {
        phase = Phase.ENDED;
        service.ended(id, List.of(hold));
    }

    @Override
    public String toString() {
        return "capture " + id + " of " + blueprint + " (" + state + ")";
    }
}
