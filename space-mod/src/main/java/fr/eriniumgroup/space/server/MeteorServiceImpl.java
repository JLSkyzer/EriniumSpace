package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.config.SettingPlace;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.meteors.CraterProblem;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorCrater;
import fr.eriniumgroup.space.api.meteors.MeteorCraterLaw;
import fr.eriniumgroup.space.api.meteors.MeteorMoment;
import fr.eriniumgroup.space.api.meteors.MeteorService;
import fr.eriniumgroup.space.api.meteors.MeteorSpawnEvent;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.meteors.MeteorStep;
import fr.eriniumgroup.space.api.meteors.MeteorTrajectory;
import fr.eriniumgroup.space.api.meteors.ResourceSpec;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.flight.FlightMath;
import fr.eriniumgroup.space.core.meteors.Ablation;
import fr.eriniumgroup.space.core.meteors.Trajectory;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpaceShape;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.commands.arguments.ParticleArgument;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;

/**
 * Les météorites : celles qui volent, les cratères qui attendent d'être posés, et le compte de leurs fins. Rien n'est
 * sauvegardé : une météorite en vol ne survit pas à un arrêt. Fil du serveur.
 */
final class MeteorServiceImpl implements MeteorService {
    /** Combien de météorites finies restent consultables. */
    private static final int KEPT = 64;
    private static final int RETRY_TICKS = 20;

    private final SpaceServer space;
    private final Map<UUID, MeteorFlight> flights = new LinkedHashMap<>();
    private final Map<UUID, MeteorFlight> ended = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, MeteorFlight> eldest) {
            return size() > KEPT;
        }
    };
    /** Les météorites arrivées dont le cratère attend que la place soit libre. */
    private final List<MeteorFlight> waiting = new ArrayList<>();
    private final Map<Meteor.State, Long> counts = new EnumMap<>(Meteor.State.class);
    private final Set<Id> broken = new HashSet<>();
    private long tickNanos;
    private long maxTickNanos;
    /** Où étaient les engins à la fin du tick d'avant, tant qu'une météorite vole. */
    private final Map<UUID, Before> before = new HashMap<>();
    /** Les engins de ce tick, lus une fois pour toutes les météorites. */
    private List<Craft> crafts = List.of();
    /** Le plus de cratères en attente retentés dans un même tick, depuis la dernière remise à zéro (essais). */
    private int mostRetries;

    /** La place d'un engin à la fin d'un tick, en blocs, et sa vitesse. */
    private record Before(Id dimension, Vec3d at, double speed) {
    }

    /**
     * Un engin pendant un tick : il va tout droit d'une place à l'autre.
     *
     * @param from   sa place à la fin du tick d'avant ; celle de maintenant s'il a sauté ou s'il n'était pas là
     * @param to     sa place maintenant
     * @param shape  la forme que son profil déclare, {@code null} s'il n'en dit rien
     * @param radius le rayon de cette forme
     */
    record Craft(UUID id, VesselBody body, Id dimension, Vec3d from, Vec3d to, Quat orientation,
            @Nullable SpaceShape shape, double radius) {
    }

    MeteorServiceImpl(SpaceServer space) {
        this.space = space;
    }

    SpaceServer space() {
        return space;
    }

    // Lancer

    @Override
    public Meteor spawn(ServerLevel level, MeteorSpec spec) {
        onServerThread();
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(spec, "spec");
        if (space.server().getLevel(level.dimension()) != level) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "this world is not open");
        }
        SettingPlace from = space.environment().place(level,
                BlockPos.containing(spec.entry().x(), spec.entry().y(), spec.entry().z()));
        double maxSpeed = SpaceConfig.METEOR_MAX_SPEED.at(from);
        if (spec.velocity().length() > maxSpeed) {
            throw new IllegalArgumentException("a meteor at " + spec.velocity().length()
                    + " m/s is faster than meteors.maxSpeed (" + maxSpeed + ")");
        }
        BlockState block = block(level, spec);
        ParticleOptions particle = particle(level, spec);
        check(level, spec.resources());
        if (!spec.trajectory().equals(MeteorSpec.BALLISTIC) && trajectory(spec.trajectory()) == null) {
            throw new IllegalArgumentException("no trajectory law named " + spec.trajectory());
        }
        if (!spec.crater().equals(MeteorSpec.BOWL) && !spec.crater().equals(MeteorSpec.NO_CRATER)
                && crater(spec.crater()) == null) {
            throw new IllegalArgumentException("no crater law named " + spec.crater());
        }
        Id dimension = Convert.dimension(level);
        limits(from, dimension, spec.kind(), spec.entry());
        Vec3d entry = spec.entry();
        // Partir d'un chunk absent ne se peut que pour qui attend ou charge.
        if (spec.unloadedChunks().orElseGet(() -> SpaceConfig.METEOR_UNLOADED_CHUNKS.at(from))
                == MeteorSpec.UnloadedChunks.ABANDON && entry.y() < level.getMaxBuildHeight() && level.getChunkSource()
                .getChunkNow(BlockPos.containing(entry.x(), entry.y(), entry.z()).getX() >> 4,
                        BlockPos.containing(entry.x(), entry.y(), entry.z()).getZ() >> 4) == null) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "a meteor cannot start in a chunk that is not loaded");
        }
        if (!accepted(new MeteorSpawnEvent(level, spec))) {
            throw new SpaceRefusedException(SpaceRefusedException.CANCELLED, "a listener refused the meteor");
        }
        MeteorFlight flight = new MeteorFlight(this, level, dimension, spec, block, particle);
        if (flights.isEmpty()) {
            remember();
        }
        flights.put(flight.id(), flight);
        flight.announce();
        return flight;
    }

    private void limits(SettingPlace from, Id dimension, Id kind, Vec3d entry) {
        int max = SpaceConfig.METEOR_MAX_ACTIVE.get();
        Map<String, Integer> quotas = EriniumSpace.registrations().meteorQuotas;
        Integer own = quotas.get(kind.namespace());
        if (own != null && max > 0) {
            // Son quota à lui : elles ne prennent pas sur les autres. maxActive à 0 arrête tout le monde.
            long mine = flights.values().stream()
                    .filter(flight -> flight.spec().kind().namespace().equals(kind.namespace())).count();
            if (mine >= own) {
                throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED,
                        "the meteor quota of " + kind.namespace() + " is " + own);
            }
        } else if (flights.values().stream()
                .filter(flight -> !quotas.containsKey(flight.spec().kind().namespace())).count() >= max) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED, "meteors.maxActive is " + max);
        }
        double near = SpaceConfig.METEOR_AREA_CHUNKS.at(from) * 16.0;
        int here = SpaceConfig.METEOR_MAX_PER_AREA.at(from);
        long crowd = flights.values().stream().filter(flight -> flight.dimension().equals(dimension)
                && Math.hypot(flight.position().x() - entry.x(), flight.position().z() - entry.z()) <= near).count();
        if (crowd >= here) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED, "meteors.maxPerChunkRadius is " + here
                    + " within meteors.areaChunks");
        }
    }

    @Nullable
    private static BlockState block(ServerLevel level, MeteorSpec spec) {
        if (spec.block().isEmpty()) {
            return null;
        }
        BlockState state = state(level, spec.block().get());
        if (state.isAir()) {
            throw new IllegalArgumentException("air cannot be shown: leave the block out");
        }
        return state;
    }

    private static BlockState state(ServerLevel level, String text) {
        try {
            return BlockStateParser.parseForBlock(level.holderLookup(Registries.BLOCK), text, false).blockState();
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException("unknown block state '" + text + "': " + e.getMessage());
        }
    }

    private static void check(ServerLevel level, ResourceSpec resources) {
        resources.blocks().forEach(entry -> state(level, entry.state()));
    }

    @Nullable
    private static ParticleOptions particle(ServerLevel level, MeteorSpec spec) {
        if (spec.particle().isEmpty() || spec.particles() == 0) {
            return null;
        }
        try {
            return ParticleArgument.readParticle(new StringReader(spec.particle().get()),
                    level.holderLookup(Registries.PARTICLE_TYPE));
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException("unknown particle '" + spec.particle().get() + "': " + e.getMessage());
        }
    }

    // Lois

    @Nullable
    private static MeteorTrajectory trajectory(Id id) {
        return EriniumSpace.registrations().meteorTrajectories.get(id).orElse(null);
    }

    @Nullable
    private static MeteorCraterLaw crater(Id id) {
        return EriniumSpace.registrations().meteorCraters.get(id).orElse(null);
    }

    /** Le pas suivant selon la loi de cette météorite ; {@code null} si la loi est en panne. */
    @Nullable
    MeteorStep step(MeteorMoment moment) {
        Id id = moment.spec().trajectory();
        try {
            if (id.equals(MeteorSpec.BALLISTIC)) {
                return ballistic(moment);
            }
            return Objects.requireNonNull(Objects.requireNonNull(trajectory(id), "no such law").step(moment), "no step");
        } catch (RuntimeException e) {
            report(id, e);
            return null;
        }
    }

    private MeteorStep ballistic(MeteorMoment moment) {
        SettingPlace at = space.environment().place(moment.level(), BlockPos.containing(moment.position().x(),
                moment.position().y(), moment.position().z()));
        // Le rayon rétrécit avec la masse : la densité du corps reste la même.
        double radius = moment.spec().radius() * Math.cbrt(moment.mass() / moment.spec().mass());
        double area = SpaceConfig.METEOR_DRAG.at(at) * Math.PI * radius * radius;
        Trajectory.State next = Trajectory.step(moment.position(), moment.velocity(), moment.gravity(),
                moment.airDensity(), area, moment.mass(), moment.seconds());
        double mass = Ablation.massAfter(moment.mass(), moment.velocity().length(), moment.airDensity(), area,
                SpaceConfig.METEOR_ABLATION.at(at), moment.seconds());
        return new MeteorStep(next.position(), next.velocity(), mass);
    }

    /** Le cratère de la loi de cette météorite, vide pour aucun ou si la loi est en panne. */
    Optional<MeteorCrater> crater(fr.eriniumgroup.space.api.meteors.MeteorImpact impact) {
        Id id = impact.meteor().spec().crater();
        try {
            if (id.equals(MeteorSpec.NO_CRATER)) {
                return Optional.empty();
            }
            return id.equals(MeteorSpec.BOWL) ? CraterPlan.bowl(impact)
                    : Objects.requireNonNull(Objects.requireNonNull(crater(id), "no such law").crater(impact), "no answer");
        } catch (RuntimeException e) {
            report(id, e);
            ((MeteorFlight) impact.meteor()).craterLawFailed();
            return Optional.empty();
        }
    }

    private void report(Id law, RuntimeException error) {
        if (broken.add(law)) {
            EriniumSpace.LOGGER.error("The meteor law {} failed; said once", law, error);
        }
    }

    /** Annonce ce qui ne s'annule pas ; un écouteur qui lève est journalisé. */
    static void publish(Event event) {
        try {
            MinecraftForge.EVENT_BUS.post(event);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("A listener of {} failed", event.getClass().getSimpleName(), e);
        }
    }

    @Override
    public Collection<Meteor> awaitingCrater() {
        onServerThread();
        return List.copyOf(waiting);
    }

    /** Vrai si aucun écouteur n'a annulé l'événement ; un écouteur qui lève refuse. */
    static boolean accepted(Event event) {
        try {
            return !MinecraftForge.EVENT_BUS.post(event);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("A listener of {} failed, refused", event.getClass().getSimpleName(), e);
            return false;
        }
    }

    // Le tick

    void tick() {
        if (flights.isEmpty() && waiting.isEmpty()) {
            tickNanos = 0;
            return;
        }
        long start = System.nanoTime();
        crafts = flights.isEmpty() ? List.of() : read();
        for (MeteorFlight flight : List.copyOf(flights.values())) {
            try {
                flight.tick();
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Space: meteor {} failed, abandoned", flight.id(), e);
                flight.end(Meteor.State.ABANDONED);
            }
        }
        crafts = List.of();
        remember();
        // Un seul cratère en attente par tick : rien ne borne leur nombre, et chacun retrie tout son plan. Ceux qu'on retente
        // repassent en queue : au-delà de RETRY_TICKS en attente, chacun revient simplement moins souvent.
        int retries = 0;
        for (MeteorFlight flight : waiting) {
            if (flight.retryDue()) {
                retries++;
                SpaceServer.guard("meteor crater", () -> place(flight));
                break;
            }
        }
        mostRetries = Math.max(mostRetries, retries);
        tickNanos = System.nanoTime() - start;
        maxTickNanos = Math.max(maxTickNanos, tickNanos);
    }

    // Les engins qu'elles croisent

    List<Craft> crafts() {
        return crafts;
    }

    /** Retient où sont les engins : le chemin du prochain tick part de là. */
    private void remember() {
        before.clear();
        if (flights.isEmpty()) {
            return;
        }
        space.vessels().loadedBodies().forEach((id, body) -> {
            WorldPos at = location(id, body);
            if (at != null) {
                before.put(id, new Before(at.dimension(), at.position(), speed(id, body)));
            }
        });
    }

    @Nullable
    private static WorldPos location(UUID id, VesselBody body) {
        WorldPos at = ModCalls.ask("body of vessel " + id, null, body::location);
        return at == null || !at.position().isFinite() ? null : at;
    }

    private static double speed(UUID id, VesselBody body) {
        double speed = body instanceof PilotableBody pilot
                ? ModCalls.ask("body of vessel " + id, Vec3d.ZERO, pilot::velocity).length() : 0;
        return Double.isFinite(speed) ? speed : 0;
    }

    private List<Craft> read() {
        List<Craft> found = new ArrayList<>();
        space.vessels().loadedBodies().forEach((id, body) -> {
            WorldPos now = location(id, body);
            if (now == null) {
                return;
            }
            Profiles.Known known = space.feeder().known(Ref.vessel(id));
            boolean shaped = known != null && known.dressed();
            found.add(new Craft(id, body, now.dimension(), from(id, body, now), now.position(), now.orientation(),
                    shaped ? known.shape : null, shaped ? known.radius : 0));
        });
        return found;
    }

    /** D'où part cet engin : la règle du saut est celle du vol, un déplacement plus long que sa vitesse n'est pas un chemin. */
    private Vec3d from(UUID id, VesselBody body, WorldPos now) {
        Before was = before.get(id);
        if (was == null || !was.dimension().equals(now.dimension()) || space.flights().jumped(id)) {
            return now.position();
        }
        double factor = body instanceof PilotableBody pilot
                ? ModCalls.ask("body of vessel " + id, 1.0, pilot::distanceFactor) : 1;
        double limit = FlightMath.stepLimit(SpaceConfig.MAX_STEP.get(), Math.max(was.speed(), speed(id, body)), factor);
        return now.position().minus(was.at()).length() > limit ? now.position() : was.at();
    }

    /**
     * Trie le cratère voulu d'une météorite et soumet sa pose. Une place pas encore libre (chunk non chargé, engin, autre
     * construction) la garde en attente.
     */
    void place(MeteorFlight flight) {
        MeteorCrater crater = flight.wanted();
        if (crater == null) {
            waiting.remove(flight);
            return;
        }
        ServerLevel level = flight.level();
        flight.loadFor(crater);
        CraterPlan.Filtered filtered = CraterPlan.filter(space, level, crater);
        flight.refused(filtered.refused());
        // Pourquoi il faut retenter, le cas échéant.
        CraterProblem later = filtered.busy() ? new CraterProblem(SpaceRefusedException.BUSY,
                Notice.of("crater.busy", "another construction holds the place"), false) : null;
        if (later == null && filtered.crater().isPresent()) {
            MeteorCrater sorted = filtered.crater().get();
            int perTick = SpaceConfig.METEOR_CRATER_BLOCKS_PER_TICK.at(space.environment().place(level,
                    sorted.origin()));
            try {
                StructureJob<StructureResult> job = space.structures().place(sorted.plan())
                        .at(flight.dimension(), sorted.origin()).replaceNonAir(true).pace(perTick * 20).submit();
                flight.placed(job);
                waiting.remove(flight);
                return;
            } catch (SpaceRefusedException e) {
                Id reason = e.reason();
                if (reason.equals(SpaceRefusedException.UNREACHABLE) || reason.equals(SpaceRefusedException.IN_USE)
                        || reason.equals(SpaceRefusedException.OVERLAP)
                        || reason.equals(SpaceRefusedException.LIMIT_REACHED)) {
                    later = new CraterProblem(reason, Failures.notice(e), false);
                } else {
                    waiting.remove(flight);
                    flight.failed(reason, Failures.notice(e));
                    return;
                }
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Space: the crater of meteor {} cannot be placed", flight.id(), e);
                waiting.remove(flight);
                flight.failed(CraterProblem.FAILED, Failures.notice(e));
                return;
            }
        }
        // Annulée pendant la soumission (un écouteur de la construction) : plus rien à attendre.
        if (flight.wanted() == null) {
            waiting.remove(flight);
            return;
        }
        if (later == null) {
            // Il ne reste rien à écrire.
            flight.placed(null);
            waiting.remove(flight);
        } else if (flight.expired(SpaceConfig.METEOR_CRATER_RETRY_SECONDS.at(flight.place()) * 20L)) {
            waiting.remove(flight);
            flight.failed(later.reason(), later.message());
        } else {
            flight.retryIn(RETRY_TICKS);
            waiting.remove(flight);
            waiting.add(flight);
            // En dernier : un écouteur peut annuler la météorite.
            flight.delayed(later.reason(), later.message());
        }
    }

    void drop(MeteorFlight flight) {
        waiting.remove(flight);
    }

    void ended(MeteorFlight flight, Meteor.State state) {
        flights.remove(flight.id());
        ended.put(flight.id(), flight);
        counts.merge(state, 1L, Long::sum);
    }

    // Vie du serveur

    void unloaded(ServerLevel level) {
        List.copyOf(flights.values()).stream().filter(flight -> flight.level() == level)
                .forEach(flight -> flight.end(Meteor.State.CANCELLED));
        List.copyOf(waiting).stream().filter(flight -> flight.level() == level).forEach(flight -> {
            waiting.remove(flight);
            flight.failed(SpaceRefusedException.UNREACHABLE,
                    Notice.of("crater.world_closed", "its world was closed"));
        });
    }

    void stop() {
        List.copyOf(flights.values()).forEach(flight -> flight.end(Meteor.State.CANCELLED));
        waiting.clear();
    }

    // Le service

    @Override
    public Collection<Meteor> active() {
        onServerThread();
        return List.copyOf(flights.values());
    }

    @Override
    public Optional<Meteor> get(UUID id) {
        onServerThread();
        MeteorFlight flight = flights.get(id);
        return Optional.ofNullable(flight != null ? flight : ended.get(id));
    }

    @Override
    public long count(Meteor.State state) {
        onServerThread();
        return counts.getOrDefault(state, 0L);
    }

    @Override
    public int clear() {
        onServerThread();
        List<MeteorFlight> all = List.copyOf(flights.values());
        all.forEach(MeteorFlight::cancel);
        List.copyOf(waiting).forEach(MeteorFlight::cancel);
        return all.size();
    }

    long tickNanos() {
        return tickNanos;
    }

    long maxTickNanos() {
        return maxTickNanos;
    }

    void resetMeasures() {
        maxTickNanos = 0;
        mostRetries = 0;
    }

    int mostRetries() {
        return mostRetries;
    }

    /** {@return combien de météorites, en vol, en attente ou gardées finies, retiennent encore ce monde} */
    int holding(ServerLevel level) {
        return (int) Stream.of(flights.values(), ended.values(), waiting).flatMap(Collection::stream).distinct()
                .filter(flight -> flight.level() == level).count();
    }

    void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }
}
