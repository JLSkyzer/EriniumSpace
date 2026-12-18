package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.VesselUndockEvent;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.BodySeat;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.fleet.Passage;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/**
 * Les engins qui passent d'un monde à un autre avec leur équipage et leur état. L'arrivée est chargée d'abord, sans
 * bloquer le tick ; puis, d'un seul tick : une note est écrite, les attaches sont défaites, les occupants descendent,
 * l'engin change de monde, et chacun retrouve sa place. Un échec laisse tout au départ. Une note restée d'un arrêt est
 * résolue par l'endroit où est réellement l'engin. Fil du serveur.
 */
final class Passages {
    /** La cause d'immobilisation d'un engin pendant son passage, puis tant que son véhicule n'est pas en vol. */
    static final Id HELD = new Id(EriniumSpace.ID, "passage");
    private static final int ARRIVAL_RADIUS = 2;
    /** Les ticks avant de retenter un passage qui a échoué. */
    private static final int RETRY_TICKS = 100;
    private static final long MAXIMUM_NANOS = 30_000_000_000L;
    /** Au-delà, une note dont l'engin ne se montre pas ne tient plus de chunks ; elle reste. */
    private static final int SEARCH_TICKS = 600;
    private static final TicketType<ChunkPos> TICKET =
            TicketType.create("eriniumspace_passage", Comparator.comparingLong(ChunkPos::toLong), 40);

    /**
     * Ce qu'on demande.
     *
     * @param vessel      le véhicule
     * @param to          le monde d'arrivée
     * @param at          la place d'arrivée
     * @param arrival     l'état du véhicule une fois arrivé, lu juste avant la copie
     * @param velocity    la vitesse à reposer à l'arrivée, ou {@code null} pour laisser l'engin immobilisé
     * @param wanted      vrai tant que le passage a encore lieu d'être
     * @param exit        le sens du voile : vers l'espace ou vers un monde
     * @param body        l'astre dont le voile porte le nom, ou {@code null}
     * @param arrived     ce qu'on fait une fois l'engin arrivé
     * @param failed      ce qu'on fait quand rien n'est parti
     */
    record Order(UUID vessel, ServerLevel to, WorldPos at, Function<PilotableBody, VesselState> arrival,
            @Nullable Function<PilotableBody, Vec3d> velocity, Predicate<FleetVessel> wanted, boolean exit,
            @Nullable Id body, Runnable arrived, Runnable failed) {
    }

    private static final class Run {
        private final Order order;
        private final ServerLevel from;
        private final long started = System.nanoTime();
        /** Vrai quand des occupants attendent derrière le voile : c'est lui qui donne le moment. */
        private boolean veiled;

        private Run(Order order, ServerLevel from) {
            this.order = order;
            this.from = from;
        }
    }

    private final SpaceServer space;
    private final Map<UUID, Run> pending = new LinkedHashMap<>();
    /** Depuis quand on cherche l'engin de chaque note restée. */
    private final Map<UUID, Integer> searching = new HashMap<>();
    private final Map<UUID, Integer> blocked = new HashMap<>();
    private int ticks;

    Passages(SpaceServer space) {
        this.space = space;
    }

    /** Vrai tant que l'engin de ce véhicule est entre deux mondes, ou qu'on ne sait pas encore où il est. */
    boolean passing(UUID vessel) {
        return pending.containsKey(vessel) || space.vessels().passageNote(vessel).isPresent();
    }

    /** Vrai pendant le délai qui suit un échec. */
    boolean blocked(UUID vessel) {
        Integer until = blocked.get(vessel);
        return until != null && ticks < until;
    }

    /** Les places que des passages en cours vont occuper dans ce monde. */
    List<Vec3d> heading(Id dimension) {
        return pending.values().stream().map(run -> run.order.at()).filter(at -> at.dimension().equals(dimension))
                .map(WorldPos::position).toList();
    }

    /** Charge les chunks de cette place un moment, pour qu'un engin qui y attend se montre. */
    void load(WorldPos at) {
        ServerLevel level = Convert.level(space.server(), at.dimension());
        if (level != null) {
            ChunkPos chunk = new ChunkPos(block(at));
            level.getChunkSource().addRegionTicket(TICKET, chunk, ARRIVAL_RADIUS + 1, chunk);
        }
    }

    /** Faux si ce véhicule n'a pas d'engin à faire passer maintenant. */
    boolean start(Order order) {
        UUID id = order.vessel();
        if (passing(id)) {
            return false;
        }
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        if (body == null) {
            return false;
        }
        WorldPos now = ModCalls.ask("body of vessel " + id, null, body::location);
        ServerLevel from = now == null ? null : Convert.level(space.server(), now.dimension());
        if (from == null || from == order.to()) {
            return false;
        }
        List<Entity> occupants = List.copyOf(occupants(body, from).values());
        if (occupants.stream().anyMatch(entity -> space.transits().pending(entity.getUUID()))) {
            return false;
        }
        Run run = new Run(order, from);
        pending.put(id, run);
        if (!occupants.isEmpty()) {
            run.veiled = true;
            space.transits().request(order.to(), block(order.at())).passengers(occupants).preload(ARRIVAL_RADIUS)
                    .effect(TransitService.ATMOSPHERE, veil(order))
                    .validIf(entity -> entity.isAlive() && pending.get(id) == run)
                    .mover(moved -> swap(run, moved))
                    .start().whenComplete((moved, error) -> {
                        // Annulé avant le déplacement : rien n'est parti.
                        if (pending.get(id) == run) {
                            fail(run, "the veil was cancelled");
                        }
                    });
        }
        return true;
    }

    /** Ce qui est assis ou debout sur l'engin, les créatures d'abord : la première mène le voile. */
    private Map<UUID, Entity> occupants(PilotableBody body, ServerLevel level) {
        List<Entity> all = new ArrayList<>();
        ModCalls.tell("riders of a vessel body", () -> {
            for (BodySeat seat : body.seats()) {
                body.occupant(seat.name()).map(entity -> Convert.entity(space.server(), entity)).ifPresent(all::add);
            }
            all.addAll(body.carried());
        });
        all.sort(Comparator.comparing(entity -> entity instanceof ServerPlayer));
        Map<UUID, Entity> present = new LinkedHashMap<>();
        all.stream().filter(entity -> entity.isAlive() && entity.level() == level)
                .forEach(entity -> present.put(entity.getUUID(), entity));
        return present;
    }

    void tick() {
        ticks++;
        for (Run run : List.copyOf(pending.values())) {
            SpaceServer.guard("passage of vessel " + run.order.vessel(), () -> tick(run));
        }
        for (Map.Entry<UUID, Passage> note : space.vessels().passageNotes().entrySet()) {
            if (!pending.containsKey(note.getKey())) {
                SpaceServer.guard("passage note of vessel " + note.getKey(),
                        () -> resolve(note.getKey(), note.getValue()));
            }
        }
    }

    private void tick(Run run) {
        Order order = run.order;
        boolean wanted = space.vessels().record(order.vessel()).filter(order.wanted()).isPresent();
        if (!wanted) {
            fail(run, "the vessel changed");
            return;
        }
        if (run.veiled) {
            return;
        }
        ChunkPos chunk = new ChunkPos(block(order.at()));
        order.to().getChunkSource().addRegionTicket(TICKET, chunk, ARRIVAL_RADIUS + 1, chunk);
        if (order.to().isPositionEntityTicking(block(order.at()))) {
            swap(run, List.of());
        } else if (System.nanoTime() - run.started > MAXIMUM_NANOS) {
            fail(run, "arrival chunks not loaded in time");
        }
    }

    /** Tout le passage, d'un seul tick. */
    private void swap(Run run, List<Entity> veiled) {
        Order order = run.order;
        UUID id = order.vessel();
        if (pending.get(id) != run) {
            return;
        }
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        FleetVessel vessel = space.vessels().record(id).filter(order.wanted()).orElse(null);
        WorldPos now = body == null ? null : ModCalls.ask("body of vessel " + id, null, body::location);
        if (vessel == null || now == null || !now.dimension().equals(Convert.dimension(run.from))) {
            fail(run, "the craft is not where it left from");
            return;
        }
        order.to().getChunk(block(order.at()));

        // Ce qu'on emmène, relu à l'instant : quelqu'un a pu monter ou descendre pendant le chargement.
        Map<UUID, Entity> riders = occupants(body, run.from);
        Map<UUID, String> seats = new LinkedHashMap<>();
        for (BodySeat seat : body.seats()) {
            body.occupant(seat.name()).filter(riders::containsKey)
                    .ifPresent(entity -> seats.put(entity, seat.name()));
        }
        VesselState arrival = order.arrival().apply(body);
        Vec3d motion = order.velocity() == null ? null : order.velocity().apply(body);
        Vec3d before = body.velocity();
        Vec3d spin = body.angularVelocity();

        // La note d'abord, sur le disque : arrêté au milieu, on saura où chercher.
        space.vessels().notePassage(id, new Passage(arrival, order.at(), seats));
        if (!detach(vessel, body)) {
            fail(run, "a link may not be undone");
            return;
        }
        body.hold(HELD);
        riders.values().stream().filter(entity -> seats.containsKey(entity.getUUID()))
                .forEach(entity -> space.vessels().acting(() -> body.unseat(entity)));

        boolean lasting = space.vessels().keepsBody(id);
        PilotableBody copy = ModCalls.ask("body of vessel " + id, Optional.<PilotableBody>empty(),
                () -> body.changeWorld(order.to(), order.at())).orElse(null);
        if (copy == null && lasting) {
            seats.forEach((entity, seat) -> space.vessels().acting(
                    () -> body.sit(seat, riders.get(entity))));
            body.unhold(HELD);
            body.setMotion(before, spin);
            fail(run, "the craft could not change world");
            return;
        }
        if (copy != null) {
            space.vessels().adopt(id, copy);
        }
        space.vessels().setState(id, arrival);
        if (copy == null) {
            // Un corps qui ne dure pas : retiré ici, refait là-bas. Sans place pour le refaire, personne n'est emmené.
            space.vessels().rebody(id);
            if (!(arrival instanceof VesselState.Flying || arrival instanceof VesselState.Landed)) {
                riders.clear();
                seats.clear();
            }
        }

        Vec3d origin = order.at().position();
        for (Entity entity : riders.values()) {
            Vec3d offset = seats.containsKey(entity.getUUID()) ? new Vec3d(0, 1, 0)
                    : new Vec3d(entity.getX(), entity.getY(), entity.getZ()).minus(now.position());
            SpaceServer.guard("passage of " + entity.getScoreboardName(),
                    () -> carry(entity, order.to(), origin.plus(offset)));
        }
        seats.forEach((entity, seat) -> space.vessels().wantSeat(id, entity, seat));
        // Prévenu derrière le voile mais resté au départ : le voile se lève.
        veiled.stream().filter(entity -> !riders.containsKey(entity.getUUID()))
                .filter(ServerPlayer.class::isInstance).forEach(entity -> SpaceNetwork.transit((ServerPlayer) entity,
                        SpaceNetwork.TRANSIT_ABORT, run.from.dimension().location(), null, new CompoundTag()));

        if (copy != null && motion != null) {
            copy.unhold(HELD);
            copy.setMotion(motion, Vec3d.ZERO);
        }
        space.vessels().clearPassage(id);
        pending.remove(id);
        EriniumSpace.LOGGER.info("[passage] vessel {} is in {}", id, order.at().dimension());
        ModCalls.tell("arrival of vessel " + id, order.arrived());
    }

    /** Défait ce qui tient à l'engin. Faux, sans rien défaire, si un mod s'y oppose. */
    private boolean detach(FleetVessel vessel, PilotableBody body) {
        List<BodyLink> links = body.links();
        for (BodyLink link : links) {
            if (!ModCalls.accepted(new VesselUndockEvent(space.vessels().view(vessel), link, null))) {
                return false;
            }
        }
        links.forEach(link -> space.vessels().acting(() -> body.undock(link.socket())));
        return true;
    }

    private void carry(Entity entity, ServerLevel to, Vec3d at) {
        Transits.unbound(entity);
        entity.stopRiding();
        entity.teleportTo(to, at.x(), at.y(), at.z(), Set.of(), entity.getYRot(), entity.getXRot());
        Entity there = entity.isRemoved() ? to.getEntity(entity.getUUID()) : entity;
        if (there != null) {
            there.resetFallDistance();
            there.setDeltaMovement(0, 0, 0);
        }
    }

    private void fail(Run run, String reason) {
        UUID id = run.order.vessel();
        if (pending.remove(id) != run) {
            return;
        }
        space.vessels().clearPassage(id);
        blocked.put(id, ticks + RETRY_TICKS);
        EriniumSpace.LOGGER.info("[passage] vessel {} stays: {}", id, reason);
        ModCalls.tell("failed passage of vessel " + id, run.order.failed());
    }

    /** Une note sans passage en cours, d'avant un arrêt : l'engin dit s'il est arrivé. */
    private void resolve(UUID id, Passage note) {
        PilotableBody body = space.vessels().pilotable(id).orElse(null);
        if (space.vessels().record(id).isEmpty()) {
            space.vessels().clearPassage(id);
            return;
        }
        ServerLevel to = Convert.level(space.server(), note.at().dimension());
        if (body == null) {
            // Ses chunks d'arrivée sont chargés un temps : s'il y est, il se montrera.
            if (to != null && ticks - searching.computeIfAbsent(id, unused -> ticks) < SEARCH_TICKS) {
                ChunkPos chunk = new ChunkPos(block(note.at()));
                to.getChunkSource().addRegionTicket(TICKET, chunk, ARRIVAL_RADIUS + 1, chunk);
            }
            return;
        }
        searching.remove(id);
        WorldPos now = body.location();
        if (now.dimension().equals(note.at().dimension())) {
            space.vessels().setState(id, note.arrival());
            space.vessels().adopt(id, body);
            note.seats().forEach((entity, seat) -> space.vessels().wantSeat(id, entity, seat));
        }
        VesselState state = space.vessels().record(id).orElseThrow().state();
        // À l'arrêt, libre ou en trajet, son engin reste immobilisé.
        if (state instanceof VesselState.Flying || state instanceof VesselState.Landed) {
            body.unhold(HELD);
        }
        space.vessels().clearPassage(id);
    }

    private static BlockPos block(WorldPos at) {
        return Convert.block(at.position());
    }

    private CompoundTag veil(Order order) {
        CompoundTag data = new CompoundTag();
        data.putBoolean("exit", order.exit());
        if (order.body() != null) {
            data.putString("body", order.body().toString());
        }
        return data;
    }
}
