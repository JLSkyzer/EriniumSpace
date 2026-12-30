package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.meteors.CraterProblem;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorCraterEvent;
import fr.eriniumgroup.space.api.meteors.MeteorCrater;
import fr.eriniumgroup.space.api.meteors.MeteorEndEvent;
import fr.eriniumgroup.space.api.meteors.MeteorEntityHitEvent;
import fr.eriniumgroup.space.api.meteors.MeteorImpact;
import fr.eriniumgroup.space.api.meteors.MeteorImpactEvent;
import fr.eriniumgroup.space.api.meteors.MeteorMoment;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.meteors.MeteorStep;
import fr.eriniumgroup.space.api.meteors.MeteorVehicleHitEvent;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.network.MeteorCodec;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraftforge.common.MinecraftForge;

/**
 * Une météorite en vol. Le serveur la mène : à chaque tick sa loi dit où elle va, le moteur regarde ce qu'elle rencontre
 * sur ce trajet (engin, sol, chunk non chargé), puis pose à sa place le bloc qui tombe qu'on en voit.
 */
final class MeteorFlight implements Meteor {
    /** La marque du bloc affiché : relu du disque après un arrêt, il est refusé. */
    static final String SHOWN = "eriniumspace_meteor";
    private static final double SECONDS = 0.05;
    /** Le trajet d'un tick est regardé par morceaux au plus de cette longueur. */
    private static final double PIECE = 4;
    /** Sous le bas du monde de cette hauteur, elle est perdue. */
    private static final double VOID_DEPTH = 64;
    /** Au-delà, un client ne voit pas les particules, même forcées. */
    private static final double PARTICLE_REACH = 512;
    /** Le centre du bloc affiché est à mi-hauteur de l'entité. */
    private static final double HALF_BLOCK = 0.49;
    /** Les chunks d'une météorite qui charge : jamais sauvegardé, lâché cinq secondes après la dernière demande. */
    private static final TicketType<ChunkPos> TICKET = TicketType.create("eriniumspace_meteor",
            Comparator.comparingLong(ChunkPos::toLong), 100);

    private final MeteorServiceImpl service;
    /** Lâché quand plus rien n'en aura besoin : une météorite gardée consultable ne retient pas son monde. */
    @Nullable
    private ServerLevel level;
    private final Id dimension;
    private final UUID id = UUID.randomUUID();
    private final MeteorSpec spec;
    @Nullable
    private final BlockState block;
    @Nullable
    private final ParticleOptions particle;
    private Vec3d position;
    private Vec3d velocity;
    private double mass;
    private State state = State.ENTERING;
    /** Vrai dès que son vol est fini : un écouteur ou une loi peut l'annuler au milieu d'un pas. */
    private boolean over;
    private long age;
    @Nullable
    private FallingBlockEntity shown;
    private final Set<UUID> struck = new HashSet<>();
    private final Set<UUID> met = new HashSet<>();
    /** Déviée ou déplacée depuis le dernier envoi ou la dernière rencontre ; {@code moved} : sa place a été dite. */
    private boolean steered;
    private boolean moved;
    private boolean resend;
    /** Arrêtée devant un chunk non chargé. */
    private boolean waiting;
    /** Les joueurs prévenus : un joueur reconnecté ou réapparu est un autre objet, il est prévenu à nouveau. */
    private final Map<UUID, ServerPlayer> told = new HashMap<>();

    @Nullable
    private MeteorCrater wanted;
    private long waitingSince;
    private long retryAt;
    private int refused;
    @Nullable
    private StructureJob<StructureResult> job;
    @Nullable
    private String failure;
    @Nullable
    private CraterProblem problem;
    private boolean craterLawFailed;

    MeteorFlight(MeteorServiceImpl service, ServerLevel level, Id dimension, MeteorSpec spec, @Nullable BlockState block,
            @Nullable ParticleOptions particle) {
        this.service = service;
        this.level = level;
        this.dimension = dimension;
        this.spec = spec;
        this.block = block;
        this.particle = particle;
        this.position = spec.entry();
        this.velocity = spec.velocity();
        this.mass = spec.mass();
    }

    // Meteor

    @Override
    public UUID id() {
        return id;
    }

    @Override
    public MeteorSpec spec() {
        return spec;
    }

    @Override
    public Id dimension() {
        return dimension;
    }

    @Override
    public Vec3d position() {
        return position;
    }

    @Override
    public Vec3d velocity() {
        return velocity;
    }

    @Override
    public double mass() {
        return mass;
    }

    @Override
    public double radius() {
        return spec.radius() * Math.cbrt(Math.max(0, mass) / spec.mass());
    }

    @Override
    public State state() {
        return state;
    }

    @Override
    public long age() {
        return age;
    }

    @Override
    public int refusedCells() {
        return refused;
    }

    @Override
    public Optional<StructureJob<StructureResult>> craterJob() {
        return Optional.ofNullable(job);
    }

    @Override
    public Optional<String> craterFailure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public Optional<CraterProblem> craterProblem() {
        return Optional.ofNullable(problem);
    }

    @Override
    public void setPosition(Vec3d value) {
        service.onServerThread();
        if (!value.isFinite()) {
            throw new IllegalArgumentException("a meteor needs a finite position: " + value);
        }
        if (flying()) {
            position = value;
            steered = moved = resend = true;
        }
    }

    @Override
    public void setVelocity(Vec3d value) {
        service.onServerThread();
        if (!value.isFinite()) {
            throw new IllegalArgumentException("a meteor needs a finite velocity: " + value);
        }
        if (!flying()) {
            return;
        }
        double maxSpeed = SpaceConfig.METEOR_MAX_SPEED.at(place());
        if (value.length() > maxSpeed) {
            throw new IllegalArgumentException("a meteor at " + value.length() + " m/s is faster than meteors.maxSpeed ("
                    + maxSpeed + ")");
        }
        velocity = value;
        steered = resend = true;
    }

    @Override
    public void setMass(double value) {
        service.onServerThread();
        if (!(value > 0) || value > Double.MAX_VALUE) {
            throw new IllegalArgumentException("a meteor needs a positive mass: " + value);
        }
        if (flying()) {
            mass = value;
            resend = true;
        }
    }

    @Override
    public void cancel() {
        service.onServerThread();
        if (flying()) {
            end(State.CANCELLED);
        } else if (wanted != null && job == null) {
            failed(SpaceRefusedException.CANCELLED, Notice.of("crater.cancelled", "cancelled"));
            service.drop(this);
        }
    }

    private boolean flying() {
        return !over && (state == State.ENTERING || state == State.FALLING);
    }

    // Le cratère, pour le service

    ServerLevel level() {
        return level;
    }

    @Nullable
    MeteorCrater wanted() {
        return wanted;
    }

    /** La loi de cratère de cette météorite a levé. */
    void craterLawFailed() {
        craterLawFailed = true;
    }

    void refused(int cells) {
        refused = cells;
    }

    void placed(@Nullable StructureJob<StructureResult> started) {
        job = started;
        wanted = null;
        problem = null;
        failure = null;
        release();
    }

    /** Le cratère attend : dit une fois par motif. */
    void delayed(Id reason, Notice message) {
        CraterProblem before = problem;
        problem = new CraterProblem(reason, message, false);
        if (before == null || !before.reason().equals(reason)) {
            EriniumSpace.LOGGER.info("Space: the crater of meteor {} waits: {}", id(), message.text());
            MeteorServiceImpl.publish(new MeteorCraterEvent(this, problem));
        }
    }

    void failed(Id reason, Notice message) {
        problem = new CraterProblem(reason, message, true);
        failure = message.text();
        wanted = null;
        release();
        EriniumSpace.LOGGER.warn("Space: the crater of meteor {} is abandoned: {}", id(), failure);
        MeteorServiceImpl.publish(new MeteorCraterEvent(this, problem));
    }

    private void release() {
        if (over && wanted == null) {
            level = null;
        }
    }

    /** Le cratère reste en attente : pas avant ce délai, en ticks. */
    void retryIn(int ticks) {
        retryAt = level.getServer().getTickCount() + ticks;
    }

    boolean retryDue() {
        return level.getServer().getTickCount() >= retryAt;
    }

    boolean expired(long ticks) {
        return level.getServer().getTickCount() - waitingSince >= ticks;
    }

    /** Le lieu où elle est, pour les réglages. */
    SettingPlace place() {
        return service.space().environment().place(level,
                BlockPos.containing(position.x(), position.y(), position.z()));
    }

    // Le vol

    void tick() {
        if (!flying()) {
            return;
        }
        if (service.space().server().getLevel(level.dimension()) != level) {
            end(State.CANCELLED);
            return;
        }
        SettingPlace here = place();
        if (++age > SpaceConfig.METEOR_FLIGHT_SECONDS.at(here) * 20L) {
            end(State.ABANDONED);
            return;
        }
        Environment environment = service.space().environment().at(level,
                BlockPos.containing(position.x(), position.y(), position.z()));
        double gravity = environment.says(Contribution.GRAVITY) ? environment.gravity()
                : SpaceConfig.METEOR_UNSAID_GRAVITY.at(here);
        double pressure = environment.says(Contribution.PRESSURE) ? environment.pressure()
                : SpaceConfig.METEOR_UNSAID_PRESSURE.at(here);
        double density = pressure * SpaceConfig.METEOR_DENSITY_PER_KPA.at(here);
        MeteorStep step = service.step(new MeteorMoment(level, id, spec, position, velocity, mass, environment, gravity,
                density, SECONDS, age - 1));
        // Une loi (ou une couche d'environnement) peut l'avoir annulée en répondant.
        if (over) {
            return;
        }
        if (step == null || !step.position().isFinite() || !step.velocity().isFinite() || Double.isNaN(step.mass())) {
            end(State.ABANDONED);
            return;
        }
        double maxSpeed = SpaceConfig.METEOR_MAX_SPEED.at(here);
        Vec3d next = step.position();
        // Une loi qui saute plus loin qu'aucune vitesse permise : regarder un tel trajet gèlerait le serveur.
        if (next.minus(position).length() > maxSpeed * SECONDS * 2 + 1) {
            EriniumSpace.LOGGER.error("The meteor law {} jumped {} blocks in one tick: the meteor is abandoned",
                    spec.trajectory(), next.minus(position).length());
            end(State.ABANDONED);
            return;
        }
        Path path = walk(position, next);
        if (path.lost() && held(here, next)) {
            return;
        }
        if (waiting) {
            waiting = false;
            resend = true;
        }
        double speed = step.velocity().length();
        velocity = speed > maxSpeed ? step.velocity().scale(maxSpeed / speed) : step.velocity();
        mass = Math.max(0, Math.min(step.mass(), Double.MAX_VALUE));
        if (state == State.ENTERING && (density > 0 || next.y() < level.getMaxBuildHeight())) {
            state = State.FALLING;
        }
        if (mass < SpaceConfig.METEOR_BURNED_BELOW.at(here)) {
            end(State.BURNED);
            return;
        }
        Vec3d reached = path.hit() != null ? vec(path.hit().getLocation()) : path.lost() ? position : next;
        if (hitVehicle(position, reached) || hitEntities(position, reached)) {
            return;
        }
        if (path.lost()) {
            end(State.ABANDONED);
            return;
        }
        position = reached;
        if (path.hit() != null) {
            impact(path.hit());
            return;
        }
        if (position.y() < level.getMinBuildHeight() - VOID_DEPTH) {
            end(State.ABANDONED);
            return;
        }
        show();
        trail();
        announce();
    }

    /** {@return ce que fait celle-ci devant un chunk non chargé} */
    private MeteorSpec.UnloadedChunks unloaded(SettingPlace here) {
        return spec.unloadedChunks().orElseGet(() -> SpaceConfig.METEOR_UNLOADED_CHUNKS.at(here));
    }

    /**
     * Le chemin arrive dans un chunk non chargé : vrai si elle s'arrête là pour ce tick, en le demandant si elle charge.
     * Rien d'elle n'a changé : le pas sera recalculé.
     */
    private boolean held(SettingPlace here, Vec3d next) {
        MeteorSpec.UnloadedChunks rule = unloaded(here);
        if (rule == MeteorSpec.UnloadedChunks.ABANDON) {
            return false;
        }
        if (rule == MeteorSpec.UnloadedChunks.LOAD) {
            load(position, next);
        }
        if (!waiting) {
            waiting = true;
            resend = true;
        }
        show();
        announce();
        return true;
    }

    /** Demande les chunks de ce trajet, et leurs voisins, pour quelques secondes. */
    private void load(Vec3d from, Vec3d to) {
        Vec3d whole = to.minus(from);
        int pieces = Math.max(1, (int) Math.ceil(whole.length() / PIECE));
        for (int i = 0; i <= pieces; i++) {
            Vec3d at = from.plus(whole.scale((double) i / pieces));
            hold(level, (int) Math.floor(at.x()) >> 4, (int) Math.floor(at.z()) >> 4);
        }
    }

    private static void hold(ServerLevel level, int x, int z) {
        ChunkPos chunk = new ChunkPos(x, z);
        level.getChunkSource().addRegionTicket(TICKET, chunk, 1, chunk);
    }

    /** Si elle charge ce qu'il lui faut, les chunks de ce cratère ; sans effet sinon. */
    void loadFor(MeteorCrater crater) {
        BlockPos origin = crater.origin();
        if (unloaded(service.space().environment().place(level, origin)) != MeteorSpec.UnloadedChunks.LOAD) {
            return;
        }
        for (int x = origin.getX() >> 4; x <= (origin.getX() + crater.plan().sizeX() - 1) >> 4; x++) {
            for (int z = origin.getZ() >> 4; z <= (origin.getZ() + crater.plan().sizeZ() - 1) >> 4; z++) {
                hold(level, x, z);
            }
        }
    }

    /** Ce que le trajet d'un tick rencontre : un bloc, ou un chunk qu'on ne peut pas lire. */
    private record Path(@Nullable BlockHitResult hit, boolean lost) {
    }

    private Path walk(Vec3d from, Vec3d to) {
        Vec3d whole = to.minus(from);
        int pieces = Math.max(1, (int) Math.ceil(whole.length() / PIECE));
        Vec3d a = from;
        for (int i = 1; i <= pieces; i++) {
            Vec3d b = i == pieces ? to : from.plus(whole.scale((double) i / pieces));
            // Hors des hauteurs du monde il n'y a pas de bloc : le chunk peut bien manquer.
            if (Math.min(a.y(), b.y()) < level.getMaxBuildHeight() && Math.max(a.y(), b.y()) >= level.getMinBuildHeight()) {
                if (!loaded(a.x(), a.z()) || !loaded(b.x(), b.z()) || !loaded(a.x(), b.z()) || !loaded(b.x(), a.z())) {
                    return new Path(null, true);
                }
                BlockHitResult hit = clip(new Vec3(a.x(), a.y(), a.z()), new Vec3(b.x(), b.y(), b.z()));
                if (hit != null) {
                    return new Path(hit, false);
                }
            }
            a = b;
        }
        return new Path(null, false);
    }

    /** Sans jamais charger : un chunk qui n'est pas là tout de suite ne l'est pas. */
    private boolean loaded(double x, double z) {
        return level.getChunkSource().getChunkNow((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4) != null;
    }

    @Nullable
    private BlockHitResult clip(Vec3 from, Vec3 to) {
        return BlockGetter.traverseBlocks(from, to, level,
                (world, pos) -> world.getBlockState(pos).getCollisionShape(world, pos, CollisionContext.empty())
                        .clip(from, to, pos),
                world -> null);
    }

    private static Vec3d vec(Vec3 v) {
        return new Vec3d(v.x, v.y, v.z);
    }

    // Les engins

    /** Vrai si un engin arrête la météorite sur ce trajet. */
    private boolean hitVehicle(Vec3d from, Vec3d to) {
        double radius = SpaceConfig.METEOR_CRAFT_HIT_RADIUS.at(place());
        if (radius <= 0) {
            return false;
        }
        for (Map.Entry<UUID, VesselBody> entry : service.space().vessels().loadedBodies().entrySet()) {
            if (struck.contains(entry.getKey())) {
                continue;
            }
            VesselBody body = entry.getValue();
            WorldPos at = ModCalls.ask("body of vessel " + entry.getKey(), null, body::location);
            if (at == null || !at.dimension().equals(dimension)) {
                continue;
            }
            Vec3d closest = closest(from, to, at.position());
            if (closest.minus(at.position()).length() > radius) {
                continue;
            }
            struck.add(entry.getKey());
            steered = moved = false;
            Vec3d impulse = velocity.scale(mass * SpaceConfig.METEOR_IMPULSE_EFFICIENCY.at(place()));
            MeteorVehicleHitEvent event = new MeteorVehicleHitEvent(this, level, entry.getKey(), body, closest, impulse);
            boolean accepted = MeteorServiceImpl.accepted(event);
            // Annulée par un écouteur : elle ne pousse plus rien et ne vole plus.
            if (over) {
                return true;
            }
            if (!accepted) {
                continue;
            }
            if (body instanceof PilotableBody pilotable && event.impulse().isFinite()) {
                ModCalls.tell("impulse on vessel " + entry.getKey(),
                        () -> pilotable.applyImpulse(event.impulse(), closest));
            }
            if (over) {
                return true;
            }
            if (event.consumed()) {
                position = closest;
                end(State.IMPACTED);
                return true;
            }
            if (steered) {
                return turned(closest);
            }
        }
        return false;
    }

    // Les entités

    /** Une entité sur le trajet, où et à quelle distance. */
    private record Met(Entity entity, Vec3 point, double distance) {
    }

    /** Vrai si une entité rencontrée sur ce trajet l'arrête ou la dévie. */
    private boolean hitEntities(Vec3d from, Vec3d to) {
        Vec3 a = new Vec3(from.x(), from.y(), from.z());
        Vec3 b = new Vec3(to.x(), to.y(), to.z());
        double reach = radius();
        List<Met> found = new ArrayList<>();
        for (Entity entity : level.getEntities((Entity) null, new AABB(a, b).inflate(reach + 1),
                entity -> !entity.isSpectator() && !entity.getTags().contains(SHOWN) && !met.contains(entity.getUUID()))) {
            AABB box = entity.getBoundingBox().inflate(reach);
            Vec3 point = box.contains(a) ? a : box.clip(a, b).orElse(null);
            if (point != null) {
                found.add(new Met(entity, point, point.distanceToSqr(a)));
            }
        }
        found.sort(Comparator.comparingDouble(Met::distance).thenComparing(each -> each.entity().getUUID()));
        for (Met each : found) {
            // Un écouteur a pu la retirer en répondant à la précédente.
            if (each.entity().isRemoved()) {
                continue;
            }
            met.add(each.entity().getUUID());
            steered = moved = false;
            Vec3d point = vec(each.point());
            MeteorEntityHitEvent event = new MeteorEntityHitEvent(this, level, each.entity(), point,
                    SpaceConfig.METEOR_STOP_AT_ENTITIES.at(place()));
            boolean accepted = MeteorServiceImpl.accepted(event);
            if (over) {
                return true;
            }
            if (accepted && event.consumed()) {
                position = point;
                end(State.IMPACTED);
                return true;
            }
            if (steered) {
                return turned(point);
            }
        }
        return false;
    }

    /** Déviée à ce point : le reste de l'ancien chemin n'est pas parcouru. */
    private boolean turned(Vec3d point) {
        if (!moved) {
            position = point;
        }
        show();
        trail();
        announce();
        return true;
    }

    /** {@return le point du segment le plus proche de celui-là} */
    private static Vec3d closest(Vec3d from, Vec3d to, Vec3d point) {
        Vec3d along = to.minus(from);
        double squared = along.x() * along.x() + along.y() * along.y() + along.z() * along.z();
        if (!(squared > 0)) {
            return from;
        }
        Vec3d offset = point.minus(from);
        double share = (offset.x() * along.x() + offset.y() * along.y() + offset.z() * along.z()) / squared;
        return from.plus(along.scale(Math.max(0, Math.min(1, share))));
    }

    // Le choc

    private void impact(BlockHitResult hit) {
        BlockPos at = hit.getBlockPos().immutable();
        double hardness = level.getBlockState(at).getDestroySpeed(level, at);
        double speed = velocity.length();
        double energy = Math.min(Double.MAX_VALUE, 0.5 * mass * speed * speed);
        MeteorImpact impact = new MeteorImpact(level, this, at, position, velocity, mass, energy,
                hardness < 0 ? 1.0e9 : hardness);
        Optional<MeteorCrater> crater = service.crater(impact);
        if (over) {
            return;
        }
        int proposed = crater.map(c -> CraterPlan.filter(service.space(), level, c).refused()).orElse(0);
        refused = proposed;
        MeteorImpactEvent event = new MeteorImpactEvent(impact, crater, proposed);
        if (!MeteorServiceImpl.accepted(event)) {
            end(State.CANCELLED);
            return;
        }
        // Un écouteur a pu l'annuler lui-même, sans annuler l'événement.
        if (over) {
            return;
        }
        wanted = event.crater().orElse(null);
        waitingSince = level.getServer().getTickCount();
        if (wanted == null && craterLawFailed) {
            failed(CraterProblem.FAILED, Notice.of("crater.law_failed", "the crater law %1$s failed, see the log",
                    spec().crater()));
        }
        if (wanted != null) {
            state = State.IMPACTED;
            SpaceServer.guard("meteor crater", () -> service.place(this));
        }
        end(State.IMPACTED);
    }

    /** La fin du vol, une seule fois : le bloc affiché s'en va, les joueurs le savent, les mods aussi. */
    void end(State last) {
        if (over) {
            return;
        }
        over = true;
        state = last;
        discard();
        told.values().forEach(player -> send(player, MeteorCodec.gone(id)));
        told.clear();
        service.ended(this, last);
        MeteorEndEvent event = new MeteorEndEvent(this, level);
        SpaceServer.guard("meteor listeners", () -> MinecraftForge.EVENT_BUS.post(event));
        release();
    }

    // Ce qu'on en voit

    private void show() {
        if (block == null) {
            return;
        }
        if (!loaded(position.x(), position.z())) {
            discard();
            return;
        }
        if (shown == null || shown.isRemoved()) {
            shown = create();
            if (shown == null) {
                return;
            }
        }
        // Sans remise à zéro, le jeu retire un bloc qui tombe depuis trop longtemps ou de trop haut.
        shown.time = 1;
        shown.setPos(position.x(), position.y() - HALF_BLOCK, position.z());
        shown.setDeltaMovement(velocity.x() * SECONDS, velocity.y() * SECONDS, velocity.z() * SECONDS);
        // Sa vitesse et sa place partent à chaque tick, au lieu de tous les vingt (sonde P8).
        shown.hurtMarked = true;
        shown.hasImpulse = true;
    }

    @Nullable
    private FallingBlockEntity create() {
        FallingBlockEntity entity = EntityType.FALLING_BLOCK.create(level);
        if (entity == null) {
            return null;
        }
        // Le seul accès public à l'état d'un bloc qui tombe est sa lecture : fall() retirerait un bloc du monde.
        CompoundTag tag = entity.saveWithoutId(new CompoundTag());
        tag.put("BlockState", NbtUtils.writeBlockState(block));
        tag.putInt("Time", 1);
        entity.load(tag);
        entity.setPos(position.x(), position.y() - HALF_BLOCK, position.z());
        entity.setStartPos(entity.blockPosition());
        entity.setNoGravity(true);
        entity.noPhysics = true;
        entity.setInvulnerable(true);
        entity.disableDrop();
        entity.dropItem = false;
        entity.addTag(SHOWN);
        return level.addFreshEntity(entity) ? entity : null;
    }

    private void discard() {
        if (shown != null) {
            shown.discard();
            shown = null;
        }
    }

    /** {@return le bloc affiché, s'il y en a un} */
    @Nullable
    Entity shown() {
        return shown;
    }

    private void trail() {
        if (particle == null) {
            return;
        }
        double spread = radius();
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(position.x(), position.y(), position.z()) < PARTICLE_REACH * PARTICLE_REACH) {
                level.sendParticles(player, particle, true, position.x(), position.y(), position.z(), spec.particles(),
                        spread, spread, spread, 0);
            }
        }
    }

    /** Dit aux joueurs de son monde où elle est : tout à qui ne la connaît pas, sa place de temps en temps aux autres. */
    void announce() {
        SettingPlace here = place();
        if (!spec.announced() || !SpaceConfig.METEOR_ANNOUNCE.at(here)) {
            told.values().forEach(player -> send(player, MeteorCodec.gone(id)));
            told.clear();
            return;
        }
        long now = level.getGameTime();
        byte[] appear = null;
        byte[] move = null;
        boolean due = resend || age > 0 && age % SpaceConfig.METEOR_ANNOUNCE_TICKS.at(here) == 0;
        resend = false;
        // Arrêtée devant un chunk, un client ne doit pas la faire avancer.
        Vec3d shownVelocity = waiting ? Vec3d.ZERO : velocity;
        for (ServerPlayer player : level.players()) {
            if (told.get(player.getUUID()) != player) {
                if (appear == null) {
                    appear = MeteorCodec.appear(id, spec.kind(), dimension, position, shownVelocity, now, radius(),
                            spec.data());
                }
                told.put(player.getUUID(), player);
                send(player, appear);
            } else if (due) {
                if (move == null) {
                    move = MeteorCodec.move(id, position, shownVelocity, now, radius());
                }
                send(player, move);
            }
        }
        // Parti dans un autre monde : il n'a plus à la suivre.
        told.values().removeIf(player -> {
            if (player.level() == level || player.hasDisconnected()) {
                return player.hasDisconnected();
            }
            send(player, MeteorCodec.gone(id));
            return true;
        });
    }

    private static void send(ServerPlayer player, byte[] message) {
        if (!player.hasDisconnected()) {
            SpaceNetwork.sendMeteor(player, message);
        }
    }
}
