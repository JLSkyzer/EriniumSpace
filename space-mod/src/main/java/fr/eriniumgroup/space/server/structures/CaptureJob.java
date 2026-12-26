package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.structures.BlueprintInfo;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.BlueprintCodec;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.BlueprintEntry;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import javax.annotation.Nullable;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Une capture en cours : lit la zone un peu à chaque tick (dans {@code structures.nanosPerTick}), prend les entités d'un
 * coup, puis écrit le fichier hors du fil du serveur. La zone est verrouillée et ses chunks tenus pendant ce temps.
 */
final class CaptureJob implements StructureJob<BlueprintInfo> {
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
    @Nullable
    private final List<Box> mask;
    private final boolean withEntities;
    private final Blueprint.Builder builder;
    private final UUID hold;
    private final long volume;
    private final int sizeX;
    private final int sizeZ;
    private final Map<BlockState, String> names = new IdentityHashMap<>();
    private final List<String> notes = new ArrayList<>();
    private final CompletableFuture<BlueprintInfo> result = new CompletableFuture<>();
    private State state = State.QUEUED;
    private Phase phase = Phase.READING;
    private long cursor;
    private int unloadedTicks;
    private int moreNotes;
    private int players;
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
        this.mask = mask;
        this.withEntities = withEntities;
        this.builder = builder;
        this.hold = hold;
        this.sizeX = zone.maxX() - zone.minX() + 1;
        this.sizeZ = zone.maxZ() - zone.minZ() + 1;
        this.volume = (long) sizeX * sizeZ * (zone.maxY() - zone.minY() + 1);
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
            case READING -> 0.9 * cursor / volume;
            case ENTITIES -> 0.9;
            case WRITING -> 0.95;
            case ENDED -> state == State.DONE ? 1.0 : 0.9 * cursor / volume;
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

    boolean ended() {
        return phase == Phase.ENDED;
    }

    /** Vrai tant que le travail peut encore écrire le fichier de ce plan. */
    boolean writing() {
        return phase != Phase.ENDED;
    }

    /** Une part du travail, dans le tick du serveur. */
    void step() {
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
        long deadline = System.nanoTime() + SpaceConfig.STRUCTURES_NANOS_PER_TICK.get();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int sizeXZ = sizeX * sizeZ;
        int counter = 0;
        while (cursor < volume) {
            long index = cursor;
            int x = (int) (index % sizeX);
            int z = (int) (index / sizeX % sizeZ);
            int y = (int) (index / sizeXZ);
            cursor++;
            int worldX = zone.minX() + x;
            int worldY = zone.minY() + y;
            int worldZ = zone.minZ() + z;
            if (inMask(worldX, worldY, worldZ)) {
                pos.set(worldX, worldY, worldZ);
                BlockState block = level.getBlockState(pos);
                builder.block(x, y, z, name(block));
                if (block.hasBlockEntity()) {
                    data(level, pos, block, x, y, z);
                }
            }
            if (++counter % CLOCK_CHECK == 0 && System.nanoTime() >= deadline) {
                return;
            }
        }
        phase = Phase.ENTITIES;
    }

    private boolean inMask(int x, int y, int z) {
        if (mask == null) {
            return true;
        }
        for (Box box : mask) {
            if (box.contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    private String name(BlockState block) {
        return names.computeIfAbsent(block, BlockStateParser::serialize);
    }

    private void data(ServerLevel level, BlockPos pos, BlockState block, int x, int y, int z) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) {
            return;
        }
        try {
            CompoundTag tag = entity.saveWithId();
            tag.remove("x");
            tag.remove("y");
            tag.remove("z");
            byte[] bytes = Nbts.bytes(tag);
            if (bytes.length > Blueprint.MAX_NBT) {
                note("the data of " + name(block) + " at " + pos.toShortString() + " is " + bytes.length
                        + " bytes, over the " + Blueprint.MAX_NBT + " of a plan: the block is kept, not its data");
                return;
            }
            builder.data(x, y, z, bytes);
        } catch (RuntimeException e) {
            note("the data of " + name(block) + " at " + pos.toShortString() + " could not be saved (" + e
                    + "): the block is kept, not its data");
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
        AABB area = StructureServiceImpl.aabb(zone);
        // Un engin entré dans la zone depuis la demande : la capture a été promise sans lui, elle échoue plutôt que d'en laisser
        // une moitié.
        if (AxionBridge.assembliesIn(level, area) != 0) {
            throw new IllegalStateException("an AxionEngine craft is in the zone now: it cannot be copied, so the capture "
                    + "stops");
        }
        if (withEntities) {
            int max = SpaceConfig.STRUCTURES_MAX_ENTITIES.get();
            int taken = 0;
            for (Entity entity : level.getEntities((Entity) null, area, candidate -> true)) {
                if (entity instanceof Player) {
                    players++;
                    continue;
                }
                if (entity.isRemoved() || entity.isPassenger() || !StructureServiceImpl.inside(zone, mask, entity)) {
                    continue;
                }
                if (++taken > max) {
                    throw new IllegalStateException("more than " + max + " entities in the zone (structures.maxEntities)");
                }
                take(entity);
            }
            if (players > 0) {
                note(players + " player(s) in the zone are never captured");
            }
        }
        startWriting();
    }

    private void take(Entity entity) {
        try {
            CompoundTag tag = new CompoundTag();
            if (!entity.save(tag)) {
                note("the entity " + entity.getType().builtInRegistryHolder().key().location()
                        + " does not save: left out");
                return;
            }
            Nbts.forgetIdentity(tag);
            byte[] bytes = Nbts.bytes(tag);
            if (bytes.length > Blueprint.MAX_NBT) {
                note("the entity " + entity.getType().builtInRegistryHolder().key().location() + " is " + bytes.length
                        + " bytes, over the " + Blueprint.MAX_NBT + " of a plan: left out");
                return;
            }
            double x = clamp(entity.getX() - zone.minX(), sizeX);
            double y = clamp(entity.getY() - zone.minY(), zone.maxY() - zone.minY() + 1);
            double z = clamp(entity.getZ() - zone.minZ(), sizeZ);
            builder.entity(x, y, z, bytes);
        } catch (RuntimeException e) {
            note("an entity could not be saved (" + e + "): left out");
        }
    }

    private static double clamp(double value, int size) {
        return Math.max(0, Math.min(size, value));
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
        service.ended(this, id, hold);
    }

    @Override
    public String toString() {
        return "capture " + id + " of " + blueprint + " (" + state + ")";
    }
}
