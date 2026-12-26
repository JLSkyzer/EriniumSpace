package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.structures.BlueprintInfo;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.BlueprintCodec;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.BlueprintEntry;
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
    /** Au bout de ce nombre de ticks sans tous les chunks, le travail échoue : le serveur ne tient plus ce qu'il devait. */
    private static final int UNLOADED_TICKS = 1200;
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
    private final Blueprint.Builder builder;
    private final ZoneReader reader;
    private final UUID hold;
    private final List<String> notes = new ArrayList<>();
    private final CompletableFuture<BlueprintInfo> result = new CompletableFuture<>();
    private State state = State.QUEUED;
    private Phase phase = Phase.READING;
    private int unloadedTicks;
    private int moreNotes;
    @Nullable
    private String failure;
    @Nullable
    private CompletableFuture<Written> written;

    CaptureJob(StructureServiceImpl service, Id blueprint, Id dimension, Box zone, @Nullable List<Box> mask,
            boolean withEntities, Blueprint.Builder builder, UUID hold) {
        this.service = service;
        this.blueprint = blueprint;
        this.dimension = dimension;
        this.zone = zone;
        this.builder = builder;
        this.reader = new ZoneReader(zone, mask, withEntities, false, builder, this::note);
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
    public Optional<String> failure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public List<String> notes() {
        service.onServerThread();
        if (moreNotes == 0) {
            return List.copyOf(notes);
        }
        List<String> all = new ArrayList<>(notes);
        all.add("… and " + moreNotes + " more");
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
            throw new IllegalStateException("the world " + dimension + " is gone");
        }
        return level;
    }

    private boolean chunksLoaded(ServerLevel level) {
        for (int cx = zone.minX() >> 4; cx <= zone.maxX() >> 4; cx++) {
            for (int cz = zone.minZ() >> 4; cz <= zone.maxZ() >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    // Les blocs

    private void read() {
        ServerLevel level = level();
        if (!chunksLoaded(level)) {
            unloadedTicks++;
            if (unloadedTicks > UNLOADED_TICKS) {
                throw new IllegalStateException("the chunks of the zone were not loaded for " + UNLOADED_TICKS
                        + " ticks");
            }
            return;
        }
        unloadedTicks = 0;
        long deadline = System.nanoTime() + service.share();
        if (reader.readBlocks(level, deadline)) {
            phase = Phase.ENTITIES;
        }
    }

    // Les entités

    private void entities() {
        ServerLevel level = level();
        if (!chunksLoaded(level)) {
            unloadedTicks++;
            if (unloadedTicks > UNLOADED_TICKS) {
                throw new IllegalStateException("the chunks of the zone were not loaded for " + UNLOADED_TICKS
                        + " ticks");
            }
            return;
        }
        reader.takeEntities(level);
        startWriting();
    }

    private void note(String text) {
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
                throw new IllegalStateException("the plan would be " + file.length + " bytes, structures.maxFileBytes is "
                        + limit);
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
        failure = cause.getMessage() != null ? cause.getMessage() : cause.toString();
        state = State.FAILED;
        if (!(cause instanceof SpaceRefusedException)) {
            EriniumSpace.LOGGER.warn("The capture {} of {} failed: {}", id, blueprint, failure);
        }
        end();
        result.completeExceptionally(new IllegalStateException(failure, cause));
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
