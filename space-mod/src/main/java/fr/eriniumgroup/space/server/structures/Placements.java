package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.api.structures.MoveRequest;
import fr.eriniumgroup.space.api.structures.PlacementRequest;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.api.structures.StructureEvent;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureProcessor;
import fr.eriniumgroup.space.api.structures.StructureStartEvent;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.Mirror;
import fr.eriniumgroup.space.core.blueprint.Transform;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.structures.Placement;
import fr.eriniumgroup.space.core.structures.UndoJournal;
import fr.eriniumgroup.space.server.OwnerLimits;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;

/**
 * Les demandes de pose et de déplacement, et tout ce qui se vérifie avant d'écrire quoi que ce soit : le monde, la taille, les
 * limites, les droits, les zones déjà prises, les chunks, les engins, les places occupées. Rien n'est verrouillé, tenu ni
 * écrit tant que tout n'a pas été accepté.
 */
final class Placements {
    /** Le disque doit avoir de quoi tenir le journal : ce nombre d'octets par place, plus une marge. Non mesuré. */
    private static final long JOURNAL_BYTES_PER_PLACE = 24;
    private static final long JOURNAL_MARGIN = 1 << 20;

    private final StructureServiceImpl service;

    Placements(StructureServiceImpl service) {
        this.service = service;
    }

    // Les demandes

    PlacementRequest place(Id blueprint) {
        return new PlaceRequest(blueprint, null);
    }

    PlacementRequest place(Blueprint plan) {
        return new PlaceRequest(null, plan);
    }

    MoveRequest move() {
        return new MoveRequestImpl();
    }

    private static int pace(int blocksPerSecond) {
        if (blocksPerSecond < 0) {
            throw new IllegalArgumentException("a negative pace: " + blocksPerSecond);
        }
        return blocksPerSecond;
    }

    private final class PlaceRequest implements PlacementRequest {
        @Nullable
        private final Id blueprint;
        /** Le plan lui-même quand il n'est pas enregistré. */
        @Nullable
        private final Blueprint direct;
        private Id dimension;
        private BlockPos at;
        private String anchor;
        private int quarterTurns;
        private Mirror mirror = Mirror.NONE;
        private int pace;
        private boolean replace;
        private ServerPlayer actor;
        private boolean used;
        @Nullable
        private StructureProcessor processor;
        private boolean update;
        private boolean load;

        PlaceRequest(@Nullable Id blueprint, @Nullable Blueprint direct) {
            this.blueprint = blueprint;
            this.direct = direct;
        }

        @Override
        public PlacementRequest at(Id dimension, BlockPos at) {
            this.dimension = Objects.requireNonNull(dimension, "dimension");
            this.at = Objects.requireNonNull(at, "at").immutable();
            return this;
        }

        @Override
        public PlacementRequest anchor(String name) {
            this.anchor = Objects.requireNonNull(name, "name");
            return this;
        }

        @Override
        public PlacementRequest rotation(int quarterTurns) {
            this.quarterTurns = quarterTurns;
            return this;
        }

        @Override
        public PlacementRequest mirror(Mirror mirror) {
            this.mirror = Objects.requireNonNull(mirror, "mirror");
            return this;
        }

        @Override
        public PlacementRequest pace(int blocksPerSecond) {
            this.pace = Placements.pace(blocksPerSecond);
            return this;
        }

        @Override
        public PlacementRequest replaceNonAir(boolean replace) {
            this.replace = replace;
            return this;
        }

        @Override
        public PlacementRequest updateNeighbors(boolean update) {
            this.update = update;
            return this;
        }

        @Override
        public PlacementRequest processor(StructureProcessor processor) {
            this.processor = Objects.requireNonNull(processor, "processor");
            return this;
        }

        @Override
        public PlacementRequest loadChunks(boolean load) {
            this.load = load;
            return this;
        }

        @Override
        public PlacementRequest actor(@Nullable ServerPlayer player) {
            this.actor = player;
            return this;
        }

        @Override
        public StructureJob<StructureResult> submit() {
            service.onServerThread();
            if (used) {
                throw new IllegalStateException("a placement request is used once");
            }
            used = true;
            return placed(this);
        }
    }

    private final class MoveRequestImpl implements MoveRequest {
        private Id sourceDimension;
        private Box source;
        private Id dimension;
        private BlockPos to;
        private int quarterTurns;
        private Mirror mirror = Mirror.NONE;
        private int pace;
        private boolean replace;
        private ServerPlayer actor;
        private boolean used;
        @Nullable
        private StructureProcessor processor;
        private boolean update;
        private boolean load;

        @Override
        public MoveRequest from(Id dimension, Box source) {
            this.sourceDimension = Objects.requireNonNull(dimension, "dimension");
            this.source = Objects.requireNonNull(source, "source");
            return this;
        }

        @Override
        public MoveRequest to(Id dimension, BlockPos at) {
            this.dimension = Objects.requireNonNull(dimension, "dimension");
            this.to = Objects.requireNonNull(at, "at").immutable();
            return this;
        }

        @Override
        public MoveRequest rotation(int quarterTurns) {
            this.quarterTurns = quarterTurns;
            return this;
        }

        @Override
        public MoveRequest mirror(Mirror mirror) {
            this.mirror = Objects.requireNonNull(mirror, "mirror");
            return this;
        }

        @Override
        public MoveRequest pace(int blocksPerSecond) {
            this.pace = Placements.pace(blocksPerSecond);
            return this;
        }

        @Override
        public MoveRequest replaceNonAir(boolean replace) {
            this.replace = replace;
            return this;
        }

        @Override
        public MoveRequest updateNeighbors(boolean update) {
            this.update = update;
            return this;
        }

        @Override
        public MoveRequest processor(StructureProcessor processor) {
            this.processor = Objects.requireNonNull(processor, "processor");
            return this;
        }

        @Override
        public MoveRequest loadChunks(boolean load) {
            this.load = load;
            return this;
        }

        @Override
        public MoveRequest actor(@Nullable ServerPlayer player) {
            this.actor = player;
            return this;
        }

        @Override
        public StructureJob<StructureResult> submit() {
            service.onServerThread();
            if (used) {
                throw new IllegalStateException("a move request is used once");
            }
            used = true;
            return moved(this);
        }
    }

    // La pose

    private StructureJob<StructureResult> placed(PlaceRequest request) {
        if (request.dimension == null) {
            throw new IllegalStateException("a placement needs a place: at(dimension, position)");
        }
        ServerLevel level = service.level(request.dimension);
        if (level == null) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "the world " + request.dimension
                    + " is not loaded");
        }
        Blueprint plan = request.direct != null ? request.direct : service.readPlan(request.blueprint);
        Transform transform = new Transform(request.quarterTurns, request.mirror);
        int[] origin = Placement.origin(plan, transform, request.anchor, request.at.getX(), request.at.getY(),
                request.at.getZ());
        Box target = Placement.box(plan, transform, origin);
        checkZone(level, target);
        int maxEntities = SpaceConfig.STRUCTURES_MAX_ENTITIES.get();
        if (plan.entities().size() > maxEntities) {
            throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, "the plan has " + plan.entities().size()
                    + " entities, structures.maxEntities is " + maxEntities);
        }
        UUID owner = request.actor == null ? null : request.actor.getUUID();
        checkLimits(owner);
        checkNotTaken(request.dimension, target);
        if (request.actor != null) {
            service.checkBuild(request.actor, level, request.dimension, target);
        }
        // Ce qui ne se voit que dans des chunks chargés : maintenant, ou par le travail quand il les a attendus.
        boolean replace = request.replace;
        Id dimension = request.dimension;
        Runnable inChunks = () -> {
            ServerLevel here = service.level(dimension);
            checkCrafts(here, target);
            if (!replace) {
                Cells.Parser parser = new Cells.Parser(here);
                List<String> texts = plan.palette();
                BlockState[] palette = new BlockState[texts.size()];
                for (int i = 1; i < palette.length; i++) {
                    palette[i] = parser.parse(texts.get(i));
                }
                short[] cells = plan.blocks();
                checkFree(here, plan.sizeX(), plan.sizeY(), plan.sizeZ(), transform, origin,
                        (x, y, z, index) -> {
                            int entry = cells[index] & 0xFFFF;
                            return entry != 0 && palette[entry] != null && !palette[entry].isAir();
                        });
            }
        };
        if (!request.load) {
            service.checkLoaded(level, target, true);
            inChunks.run();
        }
        service.checkDisk(plan.volume());
        PlacementJob.Spec spec = new PlacementJob.Spec(UndoJournal.Kind.PLACE, request.dimension, target, null, null, plan,
                transform, origin, request.replace, request.pace, owner,
                new PlacementJob.Options(request.processor, request.update, request.load ? inChunks : null));
        return start(spec, plan.volume());
    }

    // Le déplacement

    private StructureJob<StructureResult> moved(MoveRequestImpl request) {
        if (request.source == null) {
            throw new IllegalStateException("a move needs a source: from(dimension, box)");
        }
        if (request.dimension == null) {
            throw new IllegalStateException("a move needs a target: to(dimension, position)");
        }
        ServerLevel from = service.level(request.sourceDimension);
        ServerLevel to = service.level(request.dimension);
        if (from == null) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "the world " + request.sourceDimension
                    + " is not loaded");
        }
        if (to == null) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "the world " + request.dimension
                    + " is not loaded");
        }
        Box source = request.source;
        Transform transform = new Transform(request.quarterTurns, request.mirror);
        int sx = source.maxX() - source.minX() + 1;
        int sy = source.maxY() - source.minY() + 1;
        int sz = source.maxZ() - source.minZ() + 1;
        int[] size = transform.size(sx, sy, sz);
        int[] origin = {request.to.getX(), request.to.getY(), request.to.getZ()};
        Box target = new Box(origin[0], origin[1], origin[2], origin[0] + size[0] - 1, origin[1] + size[1] - 1,
                origin[2] + size[2] - 1);
        checkZone(from, source);
        checkZone(to, target);
        if (request.sourceDimension.equals(request.dimension) && source.intersects(target)) {
            throw new SpaceRefusedException(SpaceRefusedException.OVERLAP, "the source " + source + " and the target "
                    + target + " overlap: a move does not land on itself");
        }
        UUID owner = request.actor == null ? null : request.actor.getUUID();
        checkLimits(owner);
        checkNotTaken(request.sourceDimension, source);
        checkNotTaken(request.dimension, target);
        if (request.actor != null) {
            service.checkBuild(request.actor, from, request.sourceDimension, source);
            service.checkBuild(request.actor, to, request.dimension, target);
        }
        boolean replace = request.replace;
        Id fromDimension = request.sourceDimension;
        Id toDimension = request.dimension;
        Runnable inChunks = () -> {
            ServerLevel here = service.level(fromDimension);
            ServerLevel there = service.level(toDimension);
            checkCrafts(here, source);
            checkCrafts(there, target);
            int max = SpaceConfig.STRUCTURES_MAX_ENTITIES.get();
            int count = 0;
            for (Entity entity : here.getEntities((Entity) null, StructureServiceImpl.aabb(source),
                    candidate -> true)) {
                if (!(entity instanceof Player) && !entity.isPassenger()
                        && StructureServiceImpl.inside(source, null, entity) && ++count > max) {
                    throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE,
                            "more than " + max + " entities in the zone, structures.maxEntities is " + max);
                }
            }
            if (!replace) {
                BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
                checkFree(there, sx, sy, sz, transform, origin, (x, y, z, index) -> {
                    at.set(source.minX() + x, source.minY() + y, source.minZ() + z);
                    return !here.getBlockState(at).isAir();
                });
            }
        };
        if (!request.load) {
            service.checkLoaded(from, source, true);
            service.checkLoaded(to, target, true);
            inChunks.run();
        }
        service.checkDisk(Math.max(1, (long) sx * sy * sz) * 2);
        PlacementJob.Spec spec = new PlacementJob.Spec(UndoJournal.Kind.MOVE, request.dimension, target,
                request.sourceDimension, source, null, transform, origin, request.replace, request.pace, owner,
                new PlacementJob.Options(request.processor, request.update, request.load ? inChunks : null));
        return start(spec, (long) sx * sy * sz * 2);
    }

    // Ce qui se vérifie

    /** La zone doit tenir dans le monde, et dans ce que le réglage permet. */
    private void checkZone(ServerLevel level, Box zone) {
        long height = zone.maxY() - (long) zone.minY() + 1;
        if (height > level.getHeight()) {
            throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, "the zone is " + height
                    + " blocks tall, the world holds " + level.getHeight());
        }
        double volume = ((double) zone.maxX() - zone.minX() + 1) * height * ((double) zone.maxZ() - zone.minZ() + 1);
        long maxVolume = SpaceConfig.STRUCTURES_MAX_VOLUME.get();
        if (volume > maxVolume) {
            throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, String.format(java.util.Locale.ROOT,
                    "the zone has %.0f places, structures.maxVolume is %d", volume, maxVolume));
        }
        if (!Box.WORLD.contains(zone.minX(), zone.minY(), zone.minZ()) || !Box.WORLD.contains(zone.maxX(), zone.maxY(),
                zone.maxZ()) || zone.minY() < level.getMinBuildHeight() || zone.maxY() >= level.getMaxBuildHeight()) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE,
                    "the zone " + zone + " is not inside the world: heights " + level.getMinBuildHeight() + " to "
                            + (level.getMaxBuildHeight() - 1));
        }
    }

    private void checkLimits(@Nullable UUID owner) {
        int queued = SpaceConfig.STRUCTURES_MAX_QUEUED.get();
        int all = 0;
        int mine = 0;
        for (PlacementJob job : service.placements()) {
            all++;
            if (owner != null && owner.equals(job.owner())) {
                mine++;
            }
        }
        int perOwner = owner == null ? -1 : OwnerLimits.of(service.minecraft(), OwnerLimit.STRUCTURE_JOBS,
                Owner.player(owner), SpaceConfig.STRUCTURES_JOBS_PER_OWNER.get());
        if (perOwner >= 0 && mine >= perOwner) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED, "you already have " + mine
                    + " placements or moves going, your limit (structures.jobsPerOwner or a rule) is " + perOwner);
        }
        if (queued > 0 && all >= queued) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED, all
                    + " placements or moves are going, structures.maxQueued is " + queued);
        }
    }

    private void checkNotTaken(Id dimension, Box zone) {
        if (service.locks().conflicts(dimension, zone, true)) {
            throw new SpaceRefusedException(SpaceRefusedException.OVERLAP, "another job holds a part of " + zone);
        }
    }

    private void checkCrafts(ServerLevel level, Box zone) {
        int crafts = AxionBridge.assembliesIn(level, StructureServiceImpl.aabb(zone));
        if (crafts > 0) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, crafts + " AxionEngine craft(s) are in the zone: "
                    + "AxionEngine cannot copy or move them yet, so nothing is placed or moved there");
        }
        if (crafts < 0) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "AxionEngine does not say which craft are in the "
                    + "world: nothing is placed or moved there, as a craft in it could not be copied");
        }
    }

    /** Une place du plan, dite par ses coordonnées et son indice. */
    private interface Solid {
        boolean at(int x, int y, int z, int index);
    }

    /** Sans l'accord de remplacer, chaque place où le plan pose un bloc doit être libre. */
    private static void checkFree(ServerLevel target, int sizeX, int sizeY, int sizeZ, Transform transform, int[] origin,
            Solid solid) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = 0; y < sizeY; y++) {
            for (int z = 0; z < sizeZ; z++) {
                for (int x = 0; x < sizeX; x++) {
                    if (!solid.at(x, y, z, x + sizeX * (z + sizeZ * y))) {
                        continue;
                    }
                    int[] moved = transform.apply(sizeX, sizeY, sizeZ, x, y, z);
                    at.set(origin[0] + moved[0], origin[1] + moved[1], origin[2] + moved[2]);
                    BlockState old = target.getBlockState(at);
                    if (!old.isAir() && !old.canBeReplaced()) {
                        throw new SpaceRefusedException(SpaceRefusedException.OVERLAP, "the place " + at.toShortString()
                                + " is taken by " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(old.getBlock())
                                + ": ask to replace what is there");
                    }
                }
            }
        }
    }

    /** Tout est accepté : le début est annoncé, puis les chunks sont tenus et les zones verrouillées. */
    private StructureJob<StructureResult> start(PlacementJob.Spec spec, long places) {
        PlacementJob job = new PlacementJob(service, spec);
        // Les zones sont verrouillées <b>avant</b> d'annoncer le début : un écouteur qui soumet un travail sur la même zone s'y
        // heurte, et un écouteur qui annule le travail (ou le fait lever) ne laisse rien de verrouillé.
        service.locks().lock(job.id(), spec.dimension(), spec.target(), true);
        if (spec.source() != null) {
            service.locks().lock(job.id(), spec.sourceDimension(), spec.source(), true);
        }
        StructureStartEvent event = new StructureStartEvent(job, spec.kind() == UndoJournal.Kind.MOVE
                ? StructureEvent.Kind.MOVE : StructureEvent.Kind.PLACE, spec.dimension(), spec.target());
        boolean cancelled;
        try {
            cancelled = MinecraftForge.EVENT_BUS.post(event);
        } catch (RuntimeException e) {
            service.locks().unlock(job.id());
            EriniumSpace.LOGGER.error("A listener of StructureStartEvent failed: the job is refused", e);
            throw new SpaceRefusedException(SpaceRefusedException.CANCELLED, "a listener of StructureStartEvent failed: "
                    + e);
        }
        if (cancelled || job.ended()) {
            service.locks().unlock(job.id());
            throw new SpaceRefusedException(SpaceRefusedException.CANCELLED, cancelled ? "a listener cancelled the job"
                    : "a listener cancelled the job while it was starting");
        }
        double seconds = 3600 + (double) places / Math.max(1, spec.pace() > 0 ? spec.pace() : 50);
        List<UUID> holds = new ArrayList<>();
        try {
            holds.add(service.holdFor(job.id(), spec.dimension(), spec.target(), "job", seconds).id());
            if (spec.source() != null) {
                holds.add(service.holdFor(job.id(), spec.sourceDimension(), spec.source(), "job", seconds).id());
            }
        } catch (RuntimeException e) {
            holds.forEach(service::release);
            service.locks().unlock(job.id());
            throw e;
        }
        holds.forEach(job::hold);
        service.add(job);
        return job;
    }
}
