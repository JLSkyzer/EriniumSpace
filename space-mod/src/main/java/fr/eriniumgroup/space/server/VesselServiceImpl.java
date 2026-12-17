package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.VesselArriveEvent;
import fr.eriniumgroup.space.api.event.VesselBoardEvent;
import fr.eriniumgroup.space.api.event.VesselCreateEvent;
import fr.eriniumgroup.space.api.event.VesselDepartEvent;
import fr.eriniumgroup.space.api.event.VesselLeaveEvent;
import fr.eriniumgroup.space.api.event.VesselPlaceEvent;
import fr.eriniumgroup.space.api.event.VesselRemoveEvent;
import fr.eriniumgroup.space.api.event.VesselTransferEvent;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselAttachmentType;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.VesselRequest;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.bridge.rank.RankBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.Embodiment;
import fr.eriniumgroup.space.core.fleet.Fleet;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.fleet.Flight;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.universe.SpaceContext;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Les véhicules : ce que les mods demandent, les événements qu'ils voient, les trajets qui se terminent et les corps
 * dans les mondes. Les règles d'enregistrement sont celles de {@link Fleet}. Fil du serveur seulement.
 */
final class VesselServiceImpl implements VesselService {
    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final Fleet fleet;
    private final Map<UUID, VesselBody> bodies = new HashMap<>();

    VesselServiceImpl(SpaceServer space) {
        this.space = space;
        this.fleet = new Fleet(space.simulation().store(), new Rules());
        fleet.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
        fleet.all().forEach(this::upgrade);
    }

    private final class Rules implements Fleet.SaveRules {
        @Override
        public int keyVersion(Id destinationType) {
            return types.destinationTypes.get(destinationType).map(DestinationType::keyVersion).orElse(-1);
        }

        @Override
        public String upgradeKey(Id destinationType, String key, int fromVersion) {
            return types.destinationTypes.get(destinationType).orElseThrow().upgradeKey(key, fromVersion);
        }

        @Override
        public int motionVersion(Id law) {
            return types.motions().type(law).map(MotionType::version).orElse(-1);
        }
    }

    /**
     * Au chargement : les données, les attaches et les paramètres de trajet écrits par une version plus ancienne d'un mod
     * sont convertis. Ce qui ne se convertit pas reste tel quel, à sa version.
     */
    private void upgrade(FleetVessel vessel) {
        FleetVessel changed = vessel;
        VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
        if (type != null) {
            changed = changed.withData(upgraded(vessel.data(), type, vessel.id()));
        }
        Map<Id, Blob> attachments = new HashMap<>(vessel.attachments());
        attachments.replaceAll((key, blob) -> types.attachments.get(key)
                .map(attachment -> upgraded(blob, attachment, vessel.id())).orElse(blob));
        changed = changed.withAttachments(attachments);
        if (vessel.state() instanceof VesselState.Travelling leg) {
            TrajectoryPlanner planner = types.planners.get(leg.planner()).orElse(null);
            if (planner != null && leg.version() < planner.version()) {
                try {
                    changed = changed.withState(new VesselState.Travelling(leg.from(), leg.to(), leg.departure(),
                            leg.arrival(), leg.start(), leg.planner(),
                            Objects.requireNonNull(planner.upgrade(leg.params(), leg.version())), planner.version()));
                } catch (RuntimeException e) {
                    EriniumSpace.LOGGER.error("Cannot upgrade the trip of vessel {}", vessel.id(), e);
                }
            }
        }
        if (!changed.equals(vessel)) {
            fleet.update(changed);
        }
    }

    private static Blob upgraded(Blob blob, DataType type, UUID vessel) {
        if (blob.version() >= type.dataVersion()) {
            return blob;
        }
        try {
            CompoundTag data = type.upgrade(Convert.tag(blob.bytes()), blob.version());
            return new Blob(type.dataVersion(), Convert.bytes(Objects.requireNonNull(data, "upgraded data")));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Cannot upgrade {} data of vessel {}, kept as is", type.id(), vessel, e);
            return blob;
        }
    }

    // Lectures

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    private double now() {
        return space.simulation().clock().time();
    }

    private static Vessel view(FleetVessel record) {
        return new VesselView(record);
    }

    private FleetVessel require(UUID id) {
        onServerThread();
        return fleet.get(Objects.requireNonNull(id, "id"))
                .orElseThrow(() -> new IllegalArgumentException("no vessel " + id));
    }

    @Override
    public Optional<Vessel> get(UUID id) {
        onServerThread();
        return fleet.get(id).map(VesselServiceImpl::view);
    }

    @Override
    public Collection<Vessel> all() {
        onServerThread();
        return fleet.all().stream().map(VesselServiceImpl::view).toList();
    }

    @Override
    public Collection<Vessel> ownedBy(Owner owner) {
        onServerThread();
        return fleet.ownedBy(Objects.requireNonNull(owner, "owner")).stream().map(VesselServiceImpl::view).toList();
    }

    @Override
    public Optional<Vessel> vesselOf(UUID entity) {
        onServerThread();
        return fleet.vesselOf(entity).map(VesselServiceImpl::view);
    }

    @Override
    public Optional<VesselBody> bodyOf(UUID id) {
        onServerThread();
        VesselBody body = bodies.get(id);
        return Optional.ofNullable(body != null && valid(body) ? body : null);
    }

    boolean refersTo(Id body) {
        return fleet.all().stream().anyMatch(vessel -> Flight.refersTo(vessel, body));
    }

    Optional<Pose> pose(UUID id, MotionContext context) {
        return fleet.get(id).flatMap(vessel -> pose(vessel, context));
    }

    private Optional<Pose> pose(FleetVessel vessel, MotionContext context) {
        VesselBody body = bodies.get(vessel.id());
        if (body != null && valid(body) && context.time() == now()) {
            Optional<Pose> here = ModCalls.ask("body of vessel " + vessel.id(), Optional.empty(),
                    () -> Optional.ofNullable(body.pose()));
            if (here.isPresent()) {
                return here;
            }
        }
        return Flight.pose(vessel, context, types.motions(), space.places()::leg);
    }

    // Création

    @Override
    public VesselRequest request(Id type) {
        onServerThread();
        return new Request(Objects.requireNonNull(type, "type"));
    }

    private final class Request implements VesselRequest {
        private final Id type;
        private Owner owner;
        private Label name;
        private VesselState place;
        private CompoundTag data = new CompoundTag();
        private boolean used;

        private Request(Id type) {
            this.type = type;
        }

        @Override
        public VesselRequest owner(@Nullable Owner value) {
            owner = value;
            return this;
        }

        @Override
        public VesselRequest name(Label value) {
            name = Objects.requireNonNull(value, "name");
            return this;
        }

        @Override
        public VesselRequest at(Destination destination) {
            place = new VesselState.Parked(destination);
            return this;
        }

        @Override
        public VesselRequest free(Anchor anchor) {
            place = new VesselState.Free(anchor);
            return this;
        }

        @Override
        public VesselRequest landed(Id body, Id surface, WorldPos at) {
            place = new VesselState.Landed(body, surface, at);
            return this;
        }

        @Override
        public VesselRequest data(CompoundTag value) {
            data = value.copy();
            return this;
        }

        @Override
        public Vessel create() {
            onServerThread();
            if (used) {
                throw new IllegalStateException("a vessel request is used once");
            }
            if (place == null) {
                throw new IllegalStateException("a vessel needs a place: at, free or landed");
            }
            VesselType vesselType = types.vesselTypes.get(type)
                    .orElseThrow(() -> new IllegalArgumentException("unknown vessel type " + type));
            check(place);
            used = true;
            Label label = name != null ? name
                    : Label.translatable("vessel." + type.namespace() + "." + type.path().replace('/', '.'));
            FleetVessel record = FleetVessel.create(UUID.randomUUID(), type, owner, label, place,
                    new Blob(vesselType.dataVersion(), Convert.bytes(data)));
            int limit = limit(owner);
            checkRoom(owner, limit);
            ModCalls.publish(new VesselCreateEvent(view(record)));
            Convert.refusing(() -> fleet.add(record, limit));
            embody(record.id());
            return view(fleet.get(record.id()).orElse(record));
        }
    }

    /** Le nombre de véhicules que ce propriétaire peut avoir, négatif pour aucune limite. */
    private int limit(@Nullable Owner owner) {
        OptionalInt ranked = owner == null ? OptionalInt.empty()
                : Permissions.playerOf(owner).map(RankBridge::vesselLimit).orElse(OptionalInt.empty());
        if (ranked.isPresent()) {
            return ranked.getAsInt();
        }
        int set = SpaceConfig.VESSELS_PER_OWNER.get();
        return set == 0 ? -1 : set;
    }

    private void checkRoom(@Nullable Owner owner, int limit) {
        Convert.refusing(() -> {
            fleet.checkRoom(owner, limit);
            return null;
        });
    }

    /** La place demandée par un mod existe. */
    private void check(VesselState place) {
        if (place instanceof VesselState.Parked parked) {
            Destination at = parked.at();
            boolean known = types.destinationTypes.get(at.type())
                    .map(type -> ModCalls.ask("destination " + at.type(), false,
                            () -> type.anchor(at.key(), context(now())).isPresent()))
                    .orElse(false);
            if (!known || at.type().equals(Destination.VESSEL) && parsed(at.key()).flatMap(fleet::get).isEmpty()) {
                throw new IllegalArgumentException("unknown place " + at.type() + " " + at.key());
            }
            if (outside(at)) {
                throw new IllegalArgumentException("the point " + at.key() + " is outside the box of its surface");
            }
        } else if (place instanceof VesselState.Landed landed) {
            Body body = space.universe().universe().body(landed.body())
                    .orElseThrow(() -> new IllegalArgumentException("unknown body " + landed.body()));
            Surface surface = body.surface(landed.surface())
                    .orElseThrow(() -> new IllegalArgumentException("unknown surface " + landed.surface()));
            if (!Flight.holds(surface, landed.at())) {
                throw new IllegalArgumentException(landed.at() + " is outside the surface " + surface.id());
            }
        }
    }

    /** Un point de surface dont les coordonnées dépassent le pavé : un client en propose ce qu'il veut. */
    private boolean outside(Destination to) {
        return to.asSurface().map(point -> space.universe().universe().body(point.body())
                .flatMap(body -> body.surface(point.surface()))
                .map(surface -> !surface.box().containsColumn(point.x().orElse(surface.arrivalX()),
                        point.z().orElse(surface.arrivalZ())))
                .orElse(false)).orElse(false);
    }

    private static Optional<UUID> parsed(String key) {
        try {
            return Optional.of(UUID.fromString(key));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private SpaceContext context(double time) {
        return space.places().context(time);
    }

    // Trajets

    @Override
    public Vessel travel(UUID id, Destination to) {
        FleetVessel vessel = require(id);
        if (vessel.state() instanceof VesselState.Travelling) {
            throw Convert.refused(Refused.Reason.BUSY, "vessel " + id + " is already travelling");
        }
        return depart(vessel, to);
    }

    @Override
    public Vessel redirect(UUID id, Destination to) {
        return depart(require(id), to);
    }

    private SpaceRefusedException unreachable(String why) {
        return Convert.refused(Refused.Reason.UNREACHABLE, why);
    }

    /** Vérifie la destination et rend la pose de départ. */
    private Pose departure(FleetVessel vessel, Destination to, SpaceContext context) {
        Objects.requireNonNull(to, "to");
        if (to.equals(Destination.vessel(vessel.id()))) {
            throw unreachable("a vessel cannot travel to itself");
        }
        if (context.poseOf(to).isEmpty()) {
            throw unreachable("unknown or lost destination " + to.type() + " " + to.key());
        }
        to.asSurface().ifPresent(point -> {
            boolean world = space.universe().universe().body(point.body()).flatMap(b -> b.surface(point.surface()))
                    .map(s -> Convert.level(space.server(), s.dimension()) != null).orElse(false);
            if (!world) {
                throw unreachable("the world of this surface does not exist");
            }
        });
        if (outside(to)) {
            throw unreachable("the point " + to.key() + " is outside the box of its surface");
        }
        return pose(vessel, context).orElseThrow(() -> unreachable("vessel " + vessel.id() + " has no known place"));
    }

    private Id plannerOf(FleetVessel vessel) {
        VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
        return type == null ? TrajectoryPlanner.DIRECT
                : ModCalls.ask("planner of " + vessel.type(), TrajectoryPlanner.DIRECT,
                        () -> type.planner(view(vessel)));
    }

    private TrajectoryPlanner.Plan plan(Id chosen, FleetVessel vessel, Pose from, Destination to,
            SpaceContext context) {
        TrajectoryPlanner planner = types.planners.get(chosen)
                .orElseThrow(() -> unreachable("unknown trajectory planner " + chosen));
        TrajectoryPlanner.Plan plan;
        try {
            plan = Objects.requireNonNull(planner.plan(view(vessel), from, to, context), "plan");
        } catch (SpaceRefusedException e) {
            throw e;
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Planner {} failed", chosen, e);
            throw unreachable("the planner " + chosen + " failed");
        }
        double minimum = SpaceConfig.MINIMUM_VOYAGE_SECONDS.get();
        return plan.duration() >= minimum ? plan : new TrajectoryPlanner.Plan(minimum, plan.params());
    }

    @Override
    public OptionalDouble estimate(UUID id, Destination to) {
        FleetVessel vessel = require(id);
        SpaceContext context = context(now());
        try {
            Pose from = departure(vessel, to, context);
            return OptionalDouble.of(plan(plannerOf(vessel), vessel, from, to, context).duration());
        } catch (SpaceRefusedException e) {
            return OptionalDouble.empty();
        }
    }

    private Vessel depart(FleetVessel vessel, Destination to) {
        double now = now();
        SpaceContext context = context(now);
        Pose from = departure(vessel, to, context);
        VesselDepartEvent event = new VesselDepartEvent(view(vessel), to, plannerOf(vessel),
                chosen -> plan(chosen, vessel, from, to, context));
        ModCalls.publish(event);
        TrajectoryPlanner.Plan plan = event.plan();
        TrajectoryPlanner planner = types.planners.get(event.planner())
                .orElseThrow(() -> unreachable("unknown trajectory planner " + event.planner()));
        Optional<Destination> origin = vessel.state() instanceof VesselState.Parked parked
                ? Optional.of(parked.at()) : Optional.empty();
        release(vessel.id());
        // Un auditeur a pu toucher au véhicule : on repart de ce qu'il est devenu.
        FleetVessel current = require(vessel.id());
        return view(fleet.update(current.withState(new VesselState.Travelling(origin, to, now, now + plan.duration(),
                from, event.planner(), plan.params(), planner.version()))));
    }

    @Override
    public Vessel abort(UUID id) {
        FleetVessel vessel = require(id);
        if (!(vessel.state() instanceof VesselState.Travelling leg)) {
            return view(vessel);
        }
        return place(vessel, adrift(vessel, leg));
    }

    /** Libre là où il se trouve à cet instant du trajet. */
    private VesselState.Free adrift(FleetVessel vessel, VesselState.Travelling leg) {
        Pose at = pose(vessel, context(now())).orElse(leg.start());
        return new VesselState.Free(Flight.drift(space.universe().universe(), at.position(), now()));
    }

    @Override
    public Vessel park(UUID id, Destination at) {
        FleetVessel vessel = require(id);
        VesselState next = new VesselState.Parked(Objects.requireNonNull(at, "at"));
        check(next);
        return place(vessel, next);
    }

    @Override
    public Vessel release(UUID id, Anchor anchor) {
        return place(require(id), new VesselState.Free(Objects.requireNonNull(anchor, "anchor")));
    }

    @Override
    public Vessel land(UUID id, Id body, Id surface, WorldPos at) {
        FleetVessel vessel = require(id);
        VesselState next = new VesselState.Landed(body, surface, at);
        check(next);
        return place(vessel, next);
    }

    private Vessel place(FleetVessel vessel, VesselState next) {
        ModCalls.publish(new VesselPlaceEvent(view(vessel), next));
        release(vessel.id());
        fleet.update(require(vessel.id()).withState(next));
        embody(vessel.id());
        return view(require(vessel.id()));
    }

    @Override
    public void drive(UUID id, Pose pose) {
        require(id);
        Objects.requireNonNull(pose, "pose");
        Convert.refusing(() -> fleet.drive(id, pose));
    }

    // Arrivées

    /** Les trajets terminés, et ceux dont la destination a disparu. */
    void tickTrips(boolean checkLost) {
        double now = now();
        for (FleetVessel vessel : fleet.due(now)) {
            ModCalls.tell("arrival of vessel " + vessel.id(), () -> arrive(vessel.id()));
        }
        if (!checkLost) {
            return;
        }
        for (FleetVessel vessel : fleet.all()) {
            if (vessel.state() instanceof VesselState.Travelling leg && leg.arrival() > now && lost(vessel, leg)) {
                ModCalls.tell("lost destination of vessel " + vessel.id(),
                        () -> fleet.update(vessel.withState(adrift(vessel, leg))));
            }
        }
    }

    private boolean lost(FleetVessel vessel, VesselState.Travelling leg) {
        return vessel.unreadable(leg.to()) || context(leg.arrival()).poseOf(leg.to()).isEmpty();
    }

    private void arrive(UUID id) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null || !(vessel.state() instanceof VesselState.Travelling leg) || leg.arrival() > now()
                || space.atmospheres().entering(id)) {
            return;
        }
        if (lost(vessel, leg)) {
            fleet.update(vessel.withState(adrift(vessel, leg)));
        } else if (leg.to().asSurface().isPresent()) {
            space.atmospheres().enter(view(vessel), leg);
        } else {
            arrived(id, new VesselState.Parked(leg.to()), leg.to());
        }
    }

    /** Termine un trajet : à l'arrêt ou dans le monde, puis les mods sont prévenus. */
    void arrived(UUID id, VesselState state, Destination at) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return;
        }
        fleet.update(vessel.withState(state));
        embody(id);
        Vessel view = view(require(id));
        ModCalls.accepted(new VesselArriveEvent(view, at));
        types.vesselTypes.get(vessel.type()).ifPresent(type -> ModCalls.tell("arrival rule of " + type.id(),
                () -> type.arrived(space.server(), view)));
    }

    /** Vrai si ce véhicule est toujours sur ce trajet. */
    boolean stillOn(UUID id, VesselState.Travelling leg) {
        return fleet.get(id).map(vessel -> vessel.state().equals(leg)).orElse(false);
    }

    /** Sortie d'atmosphère : le véhicule quitte son monde pour cette place, sans événement de véhicule. */
    void leaveWorld(UUID id, Anchor anchor) {
        release(id);
        fleet.get(id).ifPresent(vessel -> fleet.update(vessel.withState(new VesselState.Free(anchor))));
    }

    // Propriété, équipage, données

    @Override
    public Vessel transfer(UUID id, @Nullable Owner to) {
        FleetVessel vessel = require(id);
        if (Objects.equals(vessel.owner(), to)) {
            return view(vessel);
        }
        checkRoom(to, limit(to));
        ModCalls.publish(new VesselTransferEvent(view(vessel), to));
        return view(fleet.update(require(id).withOwner(to)));
    }

    private int capacity(FleetVessel vessel) {
        VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
        return type == null ? Integer.MAX_VALUE
                : ModCalls.ask("crew capacity of " + vessel.type(), 0, () -> type.crewCapacity(view(vessel)));
    }

    @Override
    public boolean board(UUID id, Entity entity, Id role) {
        FleetVessel vessel = require(id);
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(role, "role");
        FleetVessel other = fleet.vesselOf(entity.getUUID()).orElse(null);
        int capacity = capacity(vessel);
        if (other != null && !other.id().equals(id) || other == null && vessel.crew().size() >= capacity) {
            return false;
        }
        if (vessel.crew().contains(new CrewMember(entity.getUUID(), role))) {
            return true;
        }
        if (!ModCalls.accepted(new VesselBoardEvent(view(vessel), entity, role))) {
            return false;
        }
        return fleet.board(id, entity.getUUID(), role, capacity);
    }

    @Override
    public void leave(UUID id, UUID entity) {
        FleetVessel vessel = require(id);
        if (vessel.crew().stream().noneMatch(member -> member.entity().equals(entity))) {
            return;
        }
        ModCalls.publish(new VesselLeaveEvent(view(vessel), entity, Convert.entity(space.server(), entity), false));
        fleet.leave(id, entity);
    }

    /** La descente a lieu quoi qu'il arrive : véhicule retiré, entité disparue. */
    void forceLeave(UUID id, UUID member, @Nullable Entity entity) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return;
        }
        ModCalls.accepted(new VesselLeaveEvent(view(vessel), member, entity, true));
        if (fleet.get(id).isPresent()) {
            fleet.leave(id, member);
        }
    }

    /** Une entité disparaît pour de bon : elle n'est plus à bord. */
    void gone(Entity entity) {
        fleet.vesselOf(entity.getUUID()).ifPresent(vessel -> forceLeave(vessel.id(), entity.getUUID(), entity));
    }

    @Override
    public Vessel setData(UUID id, CompoundTag data) {
        FleetVessel vessel = require(id);
        VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
        // Sans le type, on ne sait pas sous quelle version écrire : la donnée en place est gardée.
        if (type == null) {
            throw Convert.refused(Refused.Reason.NEWER_DATA, "the mod of vessel type " + vessel.type() + " is missing");
        }
        Blob blob = Convert.refusing(() -> vessel.data().replacedBy(Convert.bytes(data), type.dataVersion()));
        return view(fleet.update(vessel.withData(blob)));
    }

    @Override
    public Vessel attach(UUID id, Id key, CompoundTag data) {
        FleetVessel vessel = require(id);
        VesselAttachmentType type = types.attachments.get(key)
                .orElseThrow(() -> new IllegalArgumentException("undeclared vessel attachment " + key));
        Blob blob = Convert.refusing(() -> vessel.attachments().getOrDefault(key, Blob.EMPTY)
                .replacedBy(Convert.bytes(data), type.dataVersion()));
        Map<Id, Blob> attachments = new HashMap<>(vessel.attachments());
        attachments.put(key, blob);
        return view(fleet.update(vessel.withAttachments(attachments)));
    }

    @Override
    public Vessel detach(UUID id, Id key) {
        FleetVessel vessel = require(id);
        if (!vessel.attachments().containsKey(key)) {
            return view(vessel);
        }
        Map<Id, Blob> attachments = new HashMap<>(vessel.attachments());
        attachments.remove(key);
        return view(fleet.update(vessel.withAttachments(attachments)));
    }

    @Override
    public Vessel rename(UUID id, Label name) {
        FleetVessel vessel = require(id);
        return view(fleet.update(vessel.withName(Objects.requireNonNull(name, "name"))));
    }

    @Override
    public Vessel repair(UUID id) {
        FleetVessel vessel = require(id);
        if (vessel.bodyLink().filter(Embodiment::wrecked).isEmpty()) {
            return view(vessel);
        }
        fleet.update(vessel.withBody(null));
        embody(id);
        return view(require(id));
    }

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking by AxionEngine attachments is not written yet")
    public DockResult dock(UUID vessel, String socket, UUID other, String otherSocket) {
        require(vessel);
        require(other);
        return bodies.containsKey(vessel) && bodies.containsKey(other) ? DockResult.REFUSED : DockResult.NO_BODY;
    }

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking by AxionEngine attachments is not written yet")
    public void undock(UUID vessel, String socket) {
        require(vessel);
    }

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking by AxionEngine attachments is not written yet")
    public List<BodyLink> links(UUID vessel) {
        return List.of();
    }

    @Override
    public void remove(UUID id) {
        onServerThread();
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return;
        }
        ModCalls.publish(new VesselRemoveEvent(view(vessel)));
        List<CrewMember> crew = new ArrayList<>(fleet.get(id).map(FleetVessel::crew).orElse(List.of()));
        crew.forEach(member -> forceLeave(id, member.entity(), Convert.entity(space.server(), member.entity())));
        release(id);
        fleet.remove(id);
    }

    // Droits

    @Override
    public boolean mayCommand(ServerPlayer player, UUID id) {
        onServerThread();
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return false;
        }
        if (space.isOperator(player)) {
            return true;
        }
        VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
        return type != null && ModCalls.allows("command rule of " + vessel.type(),
                () -> type.mayCommand(player, view(vessel)));
    }

    @Override
    public boolean mayTravel(ServerPlayer player, UUID id, Destination to) {
        onServerThread();
        Objects.requireNonNull(to, "to");
        if (!mayCommand(player, id)) {
            return false;
        }
        if (space.isOperator(player)) {
            return true;
        }
        DestinationType type = types.destinationTypes.get(to.type()).orElse(null);
        return type != null && ModCalls.allows("access rule of " + to.type(),
                () -> type.allowed(player, view(require(id)), to.key()));
    }

    @Override
    public boolean mayBoard(ServerPlayer player, UUID id, Id role) {
        onServerThread();
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return false;
        }
        if (space.isOperator(player)) {
            return true;
        }
        VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
        return type != null && ModCalls.allows("boarding rule of " + vessel.type(),
                () -> type.mayBoard(player, view(vessel), role));
    }

    // Corps

    private static boolean valid(VesselBody body) {
        return ModCalls.allows("vessel body", body::valid);
    }

    private void release(UUID id) {
        VesselBody body = bodies.remove(id);
        if (body != null) {
            ModCalls.tell("release of the body of vessel " + id, body::release);
        }
    }

    /** Demande un corps pour un véhicule posé qui n'en a pas, si son chunk est actif. */
    private void embody(UUID id) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null || bodies.containsKey(id) || !(vessel.state() instanceof VesselState.Landed landed)) {
            return;
        }
        ServerLevel level = Convert.level(space.server(), landed.at().dimension());
        if (level == null || !level.isPositionEntityTicking(BlockPos.containing(landed.at().position().x(),
                landed.at().position().y(), landed.at().position().z()))) {
            return;
        }
        for (VesselBodyProvider provider : types.bodyProviders.all()) {
            Optional<VesselBody> body = ModCalls.ask("body provider " + provider.id(), Optional.empty(),
                    () -> provider.embody(view(vessel), level, landed.at()));
            if (body.isPresent()) {
                bodies.put(id, body.get());
                return;
            }
        }
    }

    /** Les corps disparus sont lâchés, les véhicules posés en reçoivent un, la place des corps est retenue. */
    void tickBodies() {
        bodies.entrySet().removeIf(entry -> !valid(entry.getValue()));
        for (FleetVessel vessel : fleet.all()) {
            if (!(vessel.state() instanceof VesselState.Landed landed)) {
                continue;
            }
            if (!bodies.containsKey(vessel.id())) {
                embody(vessel.id());
                continue;
            }
            VesselBody body = bodies.get(vessel.id());
            ModCalls.tell("body of vessel " + vessel.id(), () -> {
                WorldPos at = body.location();
                if (at != null && !at.equals(landed.at())) {
                    fleet.update(vessel.withState(new VesselState.Landed(landed.body(), landed.surface(), at)));
                }
            });
        }
    }

    /** La place d'un véhicule posé dans son monde : celle de son corps s'il en a un. */
    Optional<WorldPos> location(Vessel vessel) {
        VesselBody body = bodies.get(vessel.id());
        if (body != null && valid(body)) {
            return Optional.ofNullable(ModCalls.ask("body of vessel " + vessel.id(), null, body::location));
        }
        return vessel.state() instanceof VesselState.Landed landed ? Optional.of(landed.at()) : Optional.empty();
    }
}
