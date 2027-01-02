package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.TravelPermissionEvent;
import fr.eriniumgroup.space.api.event.VesselArriveEvent;
import fr.eriniumgroup.space.api.event.VesselBoardEvent;
import fr.eriniumgroup.space.api.event.VesselBodyAttachedEvent;
import fr.eriniumgroup.space.api.event.VesselBodyMissingEvent;
import fr.eriniumgroup.space.api.event.VesselCreateEvent;
import fr.eriniumgroup.space.api.event.VesselDepartEvent;
import fr.eriniumgroup.space.api.event.VesselDockEvent;
import fr.eriniumgroup.space.api.event.VesselLeaveEvent;
import fr.eriniumgroup.space.api.event.VesselLinkEvent;
import fr.eriniumgroup.space.api.event.VesselPlaceEvent;
import fr.eriniumgroup.space.api.event.VesselRemoveEvent;
import fr.eriniumgroup.space.api.event.VesselSeatEvent;
import fr.eriniumgroup.space.api.event.VesselTransferEvent;
import fr.eriniumgroup.space.api.event.VesselTowEvent;
import fr.eriniumgroup.space.api.event.VesselUndockEvent;
import fr.eriniumgroup.space.api.spatial.Displacement;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselAttachmentType;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.api.vessels.BodyCause;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.BodySeat;
import net.minecraft.world.level.ChunkPos;
import fr.eriniumgroup.space.bridge.axion.BodyChanges;
import fr.eriniumgroup.space.bridge.axion.LinkRules;
import java.util.Set;
import java.util.HashSet;
import fr.eriniumgroup.space.bridge.axion.SeatRules;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.api.vessels.ForwardingPilotableBody;
import fr.eriniumgroup.space.api.vessels.LeftBody;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.PilotableBodyDecorator;
import fr.eriniumgroup.space.api.event.VesselBodyLostEvent;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.VesselRequest;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.dimensions.Origin;
import fr.eriniumgroup.space.core.dimensions.Phase;
import fr.eriniumgroup.space.core.flight.FlightGrid;
import fr.eriniumgroup.space.core.flight.FlightMath;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.Embodiment;
import fr.eriniumgroup.space.core.fleet.Fleet;
import fr.eriniumgroup.space.core.fleet.Convoy;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.fleet.Flight;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.universe.SpaceContext;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import fr.eriniumgroup.space.core.fleet.Passage;
import fr.eriniumgroup.space.core.fleet.Stray;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.stream.Stream;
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
    /** Ce qui retient un engin dont on ne sait pas à qui il est, ou qui en est un second exemplaire. {@link #freeBody} le lève. */
    private static final Id DUPLICATE = new Id(EriniumSpace.ID, "duplicate");
    /** Ce qui retient un engin dont le véhicule en a reçu un autre. */
    private static final Id REPLACED = new Id(EriniumSpace.ID, "replaced");

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final Fleet fleet;
    /** Ne s'écrit que par {@link #setBody} et {@link #dropBody}. */
    private final Map<UUID, VesselBody> bodies = new HashMap<>();
    /** Ceux dont le corps vient d'un mod : lui seul sait où ils sont, et ils bougent sans que rien ne l'écrive. */
    private final Set<UUID> selfPlaced = new HashSet<>();
    /** Depuis quel tick on cherche en vain un corps qui dure. */
    private final Map<UUID, Integer> missing = new HashMap<>();
    /** Le fournisseur de corps du moteur, essayé après ceux des mods. */
    private final Optional<VesselBodyProvider> engine;

    /** Les véhicules dont le corps qui dure ne se retrouve pas. */
    private final Set<UUID> lost = new HashSet<>();
    /** Les véhicules réparés, dont le prochain corps sera un remplaçant. */
    private final Set<UUID> repaired = new HashSet<>();
    /** Les épaves de cette suite d'écritures, tant que leur perte n'est pas acquise. */
    private final Set<UUID> falling = new HashSet<>();
    /**
     * Les corps chargés qu'aucun véhicule ne mène : ceux que les épaves ont laissés, et ceux qui ne sont plus à personne
     * ({@link Fleet#strays}). Par ce par quoi ils se reconnaissent ({@link Embodiment#handle}).
     */
    private final Map<UUID, VesselBody> loose = new HashMap<>();
    /** Vrai une fois qu'on y a mis les engins du moteur qui étaient déjà chargés : les suivants se signalent en revenant. */
    private boolean gathered;
    /** Les corps pas encore annoncés aux mods : ils attendent d'être prêts. */
    private final Map<UUID, BodyCause> unannounced = new LinkedHashMap<>();
    /** Le siège de chaque assis. */
    private final Map<UUID, Seated> seated = new HashMap<>();
    /** Les véhicules où quelqu'un a pris place sans avoir été jugé : rassis de mémoire, ou siège renommé. */
    private final Set<UUID> unjudged = new LinkedHashSet<>();
    /** Jusqu'à quel tick un joueur revenu a pour être rassis. */
    private final Map<UUID, Integer> reseating = new HashMap<>();
    /** Sur le joueur : le véhicule à un siège duquel il est, pour le savoir à son retour. */
    private static final String SEAT_TAG = "eriniumspace:seat";
    /** Les fournisseurs de corps par rang, et le tick du serveur où on les a rangés. */
    private List<VesselBodyProvider> ranked = List.of();
    private int rankedAt = -1;

    /** Les montées jugées et permises, que le siège confirme aussitôt. */
    private final Set<UUID> admitted = new HashSet<>();
    /** Les joueurs en train de se déconnecter : ils restent de leur équipage. */
    private final Set<UUID> departing = new HashSet<>();
    /** Qui a fait le dernier corps de chaque véhicule ; un corps retrouvé n'y est pas, et il dure puisqu'on l'a retrouvé. */
    private final Map<UUID, Maker> makers = new HashMap<>();
    /** Où attendent, dans la zone de vol, les corps des véhicules en route ; une place ne vaut que pour son trajet. */
    private final Map<UUID, TravelPlace> travelPlaces = new HashMap<>();
    /** Qui est monté à bord par le service et attend que le corps ait ses sièges. */
    private final Map<UUID, UUID> toSeat = new HashMap<>();
    /** Le siège précis qu'on veut rendre à qui attend d'être rassis, et jusqu'à quel tick on y tient. */
    private final Map<UUID, Wish> wishes = new HashMap<>();
    /** Les revenus dont l'engin est passé dans un autre monde pendant leur absence, et le siège qu'ils avaient. */
    private final Map<UUID, String> left = new HashMap<>();

    private record Wish(String seat, int until) {
    }

    /** @param leg ce trajet-là, et non un pareil : reparti du même lieu à la même heure, c'en est un autre */
    private record TravelPlace(VesselState.Travelling leg, WorldPos at) {
    }

    /**
     * @param lasting vrai si le véhicule tient à ce corps par un lien écrit ; sinon ce n'est qu'une image, qu'on refait
     * @param key     ce que ce corps dit de lui, {@code null} s'il n'en dit rien
     */
    private record Maker(Id provider, boolean lasting, @Nullable UUID key) {
    }

    /** Vrai pendant que le moteur assoit ou déplace lui-même : ses propres gestes ne sont pas jugés. */
    private boolean acting;
    /** Ce qui tient à chaque véhicule, tel que le moteur l'a vu : de quoi dire ce qui est rétabli, et ce qui a cédé. */
    private final Map<UUID, Map<String, BodyLink>> known = new HashMap<>();
    /**
     * Les prises dont le véhicule a lui-même fait l'attache : AxionEngine retient les paramètres de celle d'où elle part, et
     * c'est de ce bout qu'on la refait. Ce que le service n'a pas vu naître (relu après un redémarrage) n'y est pas.
     */
    private final Map<UUID, Set<String>> initiated = new HashMap<>();
    /** L'appel de {@code dock} en cours, dont l'événement est demandé quand AxionEngine a jugé l'attache possible. */
    private Docking docking;
    /** Le tick du serveur du dernier relevé des amarrages. */
    private int watched = -1_000_000;

    private record Seated(UUID vessel, BodySeat seat) {
    }

    VesselServiceImpl(SpaceServer space) {
        this.space = space;
        AxionBridge.seats(new Seats());
        AxionBridge.links(new Links());
        this.engine = AxionBridge.bodies(this::definition, this::poseWithoutBody,
                (id, pose) -> space.flights().relocate(id, pose));
        this.fleet = new Fleet(space.simulation().store(), new Rules());
        fleet.onChange(id -> space.feeder().changed(Ref.vessel(id), fleet.get(id).isEmpty()));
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

    Vessel view(FleetVessel record) {
        return new VesselView(record, lost.contains(record.id()));
    }

    private FleetVessel require(UUID id) {
        onServerThread();
        return fleet.get(Objects.requireNonNull(id, "id"))
                .orElseThrow(() -> new IllegalArgumentException("no vessel " + id));
    }

    @Override
    public Optional<Vessel> get(UUID id) {
        onServerThread();
        return fleet.get(id).map(this::view);
    }

    @Override
    public Collection<Vessel> all() {
        onServerThread();
        return fleet.all().stream().map(this::view).toList();
    }

    @Override
    public Collection<Vessel> ownedBy(Owner owner) {
        onServerThread();
        return fleet.ownedBy(Objects.requireNonNull(owner, "owner")).stream().map(this::view).toList();
    }

    @Override
    public Optional<Vessel> vesselOf(UUID entity) {
        onServerThread();
        return fleet.vesselOf(entity).map(this::view);
    }

    @Override
    public Optional<VesselBody> bodyOf(UUID id) {
        onServerThread();
        VesselBody body = bodies.get(id);
        return Optional.ofNullable(body != null && valid(body) ? body : null);
    }

    private void setBody(UUID id, VesselBody body) {
        VesselBody before = bodies.put(id, body);
        if (before != null && before != body) {
            space.integrity().bodyLost(id, before);
        }
        if (AxionBridge.placedByEngine(body) ? selfPlaced.remove(id) : selfPlaced.add(id)) {
            space.feeder().changed(Ref.vessel(id), false);
        }
    }

    @Nullable
    private VesselBody dropBody(UUID id) {
        if (selfPlaced.remove(id)) {
            space.feeder().changed(Ref.vessel(id), false);
        }
        VesselBody body = bodies.remove(id);
        if (body != null) {
            space.integrity().bodyLost(id, body);
        }
        return body;
    }

    /** Vrai si seul le corps de ce véhicule, venu d'un mod, sait où il est. */
    boolean selfPlaced(UUID id) {
        return selfPlaced.contains(id);
    }

    /** Ceux de ces véhicules qui peuvent bouger sans que rien ne l'écrive : en vol, c'est le moteur qui les place. */
    void selfPlaced(Consumer<Ref> each) {
        for (UUID id : selfPlaced) {
            if (fleet.get(id).filter(vessel -> vessel.state() instanceof VesselState.Flying).isEmpty()) {
                each.accept(Ref.vessel(id));
            }
        }
    }

    /** {@return les corps chargés et valides, par véhicule} */
    java.util.Map<UUID, VesselBody> loadedBodies() {
        Map<UUID, VesselBody> loaded = new HashMap<>();
        bodies.forEach((id, body) -> {
            if (valid(body)) {
                loaded.put(id, body);
            }
        });
        return loaded;
    }

    boolean refersTo(Id body) {
        return fleet.all().stream().anyMatch(vessel -> Flight.refersTo(vessel, body));
    }

    /** Les astres auxquels des véhicules tiennent : arrêt, route, monde ou dérive. */
    void referencedBodies(java.util.function.Consumer<Id> sink) {
        fleet.all().forEach(vessel -> Flight.bodiesOf(vessel).forEach(sink));
    }

    /** Vrai si un véhicule est en route vers cette surface. */
    boolean travellingTo(Id body, Id surface) {
        return fleet.all().stream().anyMatch(vessel -> vessel.state() instanceof VesselState.Travelling leg
                && leg.to().asSurface().map(point -> point.body().equals(body) && point.surface().equals(surface))
                        .orElse(false));
    }

    /** Vrai si un véhicule est posé ou en vol dans ce monde, ou y a son corps. */
    boolean refersToDimension(Id dimension) {
        return fleet.all().stream().anyMatch(vessel -> {
            VesselState state = vessel.state();
            if (state instanceof VesselState.Landed landed && landed.at().dimension().equals(dimension)
                    || state instanceof VesselState.Flying flying && flying.at().dimension().equals(dimension)) {
                return true;
            }
            return vessel.bodyLink().map(link -> link.at().dimension().equals(dimension)).orElse(false);
        });
    }

    Optional<Pose> pose(UUID id, MotionContext context) {
        return fleet.get(id).flatMap(vessel -> pose(vessel, context));
    }

    private Optional<Pose> pose(FleetVessel vessel, MotionContext context) {
        VesselBody body = bodies.get(vessel.id());
        // En vol, c'est le moteur qui sait où il est : le corps n'en connaît que sa place dans la zone.
        if (body != null && valid(body) && context.time() == now()
                && !(vessel.state() instanceof VesselState.Flying) && !inZone(vessel.id())) {
            Optional<Pose> here = ModCalls.ask("body of vessel " + vessel.id(), Optional.empty(),
                    () -> Optional.ofNullable(body.pose()));
            if (here.isPresent()) {
                return here;
            }
        }
        return stated(vessel, context);
    }

    /** La place que dit son état, sans regarder son corps. */
    private Optional<Pose> stated(FleetVessel vessel, MotionContext context) {
        Anchor anchor = vessel.state() instanceof VesselState.Free free ? free.anchor()
                : vessel.state() instanceof VesselState.Custom custom ? custom.anchor() : null;
        return anchor == null ? Flight.pose(vessel, context, types.motions(), space.places()::leg)
                : Optional.ofNullable(space.laws().at(Ref.vessel(vessel.id()), anchor, context));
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
        public VesselRequest state(VesselState.Custom state) {
            place = Objects.requireNonNull(state, "state");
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
                throw new IllegalStateException("a vessel needs a place: at, free, state or landed");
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
        return OwnerLimits.of(space.server(), OwnerLimit.VESSELS, owner, SpaceConfig.VESSELS_PER_OWNER.get());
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
                    .map(type -> ModCalls.askOften("destination " + at.type(), false,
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
            // Un monde que le moteur sait faire (modèle ou fournisseur) se prépare au départ : le trajet l'attend.
            if (!world && !space.surfaces().reachable(point.body(), point.surface())) {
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
        double server = SpaceConfig.MINIMUM_VOYAGE_SECONDS.get();
        OptionalDouble own = ModCalls.ask("shortest voyage of " + chosen, OptionalDouble.empty(),
                () -> planner.minimumDuration(view(vessel)));
        double minimum = own != null && own.isPresent() && own.getAsDouble() >= 0 ? own.getAsDouble() : server;
        return plan.duration() >= minimum ? plan : new TrajectoryPlanner.Plan(minimum, plan.params());
    }

    @Override
    public OptionalDouble estimate(UUID id, Destination to) {
        if (view(require(id)).wrecked()) {
            return OptionalDouble.empty();
        }
        FleetVessel vessel = require(id);
        SpaceContext context = context(now());
        try {
            Pose from = departure(vessel, to, context);
            if (keepsBody(id) && (pilotable(id).isEmpty() || zoneFor(from).isEmpty())) {
                return OptionalDouble.empty();
            }
            return OptionalDouble.of(plan(plannerOf(vessel), vessel, from, to, context).duration());
        } catch (SpaceRefusedException e) {
            return OptionalDouble.empty();
        }
    }

    private Vessel depart(FleetVessel vessel, Destination to) {
        if (view(vessel).wrecked()) {
            throw Convert.refused(Refused.Reason.WRECKED, "vessel " + vessel.id() + " is a wreck: repair it first");
        }
        settled(vessel.id());
        double now = now();
        SpaceContext context = context(now);
        Pose from = departure(vessel, to, context);
        // Le monde de la surface d'arrivée se prépare dès le départ, le temps du voyage ; une demande qui échoue sera
        // redite à l'arrivée, qui attend le monde ou se pose à l'arrêt.
        to.asSurface().ifPresent(point -> space.surfaces().awaiting(point.body(), point.surface()));
        // Un engin pilotable part avec lui dans la zone de vol ; sans zone, un corps qui dure le retient.
        Optional<FlightZone> zone = pilotable(vessel.id()).flatMap(body -> zoneFor(from));
        // Le corps d'un mod qui ne dure pas n'est pas emmené dans la zone pour un trajet : un véhicule en route n'a pas de
        // corps, il serait refait nulle part et son équipage laissé à l'altitude de sortie. Il est retiré, comme au lot 1.
        if (zone.isPresent() && !keepsBody(vessel.id()) && !inZone(vessel.id()) && !carriedOnTrips(vessel.id())) {
            zone = Optional.empty();
        }
        if (zone.isEmpty() && keepsBody(vessel.id())) {
            throw unreachable("vessel " + vessel.id() + " has a body that cannot leave its world: no flight zone");
        }
        VesselDepartEvent event = new VesselDepartEvent(view(vessel), to, plannerOf(vessel),
                chosen -> plan(chosen, vessel, from, to, context));
        ModCalls.publish(event);
        TrajectoryPlanner.Plan plan = event.plan();
        TrajectoryPlanner planner = types.planners.get(event.planner())
                .orElseThrow(() -> unreachable("unknown trajectory planner " + event.planner()));
        Optional<Destination> origin = vessel.state() instanceof VesselState.Parked parked
                ? Optional.of(parked.at()) : Optional.empty();
        if (zone.isEmpty()) {
            release(vessel.id());
        }
        // Un auditeur a pu toucher au véhicule : on repart de ce qu'il est devenu.
        FleetVessel current = require(vessel.id());
        VesselState.Travelling leg = new VesselState.Travelling(origin, to, now, now + plan.duration(),
                from, event.planner(), plan.params(), planner.version());
        if (zone.isEmpty()) {
            return view(fleet.update(current.withState(leg)));
        }
        return view(intoZone(current, leg, zone.get()));
    }

    /**
     * Donne cet état à un véhicule dont l'engin doit être immobilisé dans une zone de vol : il y est déjà, ou il y
     * passe. L'état vaut tout de suite, et revient au précédent si le passage échoue.
     */
    private FleetVessel intoZone(FleetVessel vessel, VesselState next, FlightZone zone) {
        UUID id = vessel.id();
        PilotableBody body = pilotable(id)
                .orElseThrow(() -> unreachable("the body of vessel " + id + " is not loaded"));
        WorldPos now = body.location();
        if (now.dimension().equals(zone.dimension())) {
            Company company = company(id, body);
            Map<UUID, WorldPos> places = places(company, now, now);
            untie(id, body, company);
            body.hold(Passages.HELD);
            followed(company, next, places, now);
            FleetVessel changed = fleet.update(require(id).withState(next));
            travelPlace(id, now);
            return changed;
        }
        passTo(vessel, next, zone.dimension(), freePlace(zone, now.orientation()), null, true, true, () -> {
        });
        return require(id);
    }

    /**
     * Fait passer l'engin dans un autre monde ; le véhicule a l'état demandé dès maintenant. L'orientation de {@code at}
     * est reprise de l'engin à l'instant de la copie quand {@code derived} : elle n'est alors qu'un point de départ.
     */
    private void passTo(FleetVessel vessel, VesselState next, Id dimension, WorldPos at,
            @Nullable Function<PilotableBody, Vec3d> velocity, boolean exit, boolean derived, Runnable arrived) {
        UUID id = vessel.id();
        ServerLevel to = Convert.level(space.server(), dimension);
        if (to == null) {
            throw unreachable("this server has no dimension " + dimension);
        }
        PilotableBody craft = pilotable(id).orElse(null);
        if (craft != null && keepsBody(id) && !ModCalls.allows("body of vessel " + id,
                () -> craft.canChangeWorld(to, at))) {
            throw unreachable("the body of vessel " + id + " cannot change world");
        }
        VesselState before = vessel.state();
        Runnable back = () -> fleet.get(id).filter(record -> record.state().equals(next))
                .ifPresent(record -> fleet.update(record.withState(before)));
        fleet.update(vessel.withState(next));
        if (!space.passages().start(new Passages.Order(id, to, at, before,
                (body, place) -> derived ? reoriented(next, place) : next, velocity,
                derived ? heading -> heading : null, derived,
                record -> record.state().equals(next), space.atmospheres().departureVeil(before, exit), arrived,
                back))) {
            back.run();
            throw unreachable("the craft of vessel " + id + " cannot leave now");
        }
    }

    /** Le même état, à cette place : seules la place et l'orientation d'un état posé ou en vol en dépendent. */
    private static VesselState reoriented(VesselState next, WorldPos at) {
        if (next instanceof VesselState.Flying flying) {
            return new VesselState.Flying(flying.around(), flying.offset(), at.orientation(), flying.velocity(), at);
        }
        if (next instanceof VesselState.Landed landed) {
            return new VesselState.Landed(landed.body(), landed.surface(), at);
        }
        return next;
    }

    private WorldPos freePlace(FlightZone zone, Quat orientation) {
        WorldPos free = FlightGrid.origin(zone, space.flights().freeCell(zone));
        return new WorldPos(free.dimension(), free.position(), orientation);
    }

    private Optional<FlightZone> zoneFor(Pose pose) {
        return space.flights().zoneOf(pose.position().system());
    }

    /** Vrai si l'engin de ce véhicule est dans une zone de vol. */
    boolean inZone(UUID id) {
        return pilotable(id).flatMap(body -> Optional.ofNullable(
                        ModCalls.ask("body of vessel " + id, null, body::location)))
                .map(at -> space.flights().isZone(at.dimension())).orElse(false);
    }

    /** En blocs : en deçà, un engin emmené est à sa place. */
    private static final double SETTLED = 0.5;

    /**
     * Ceux qu'un véhicule emmène avec lui, avec leur corps, et ceux qui lui sont amarrés mais restent.
     *
     * @param followers de proche en proche, sans lui
     */
    record Company(Map<UUID, PilotableBody> followers, Set<UUID> stays) {
        static Company none() {
            return new Company(new LinkedHashMap<>(), new HashSet<>());
        }
    }

    /**
     * {@return ceux qu'il emmène} Chacun est demandé aux mods ({@link VesselTowEvent}).
     *
     * @throws SpaceRefusedException un mod refuse le déplacement, ou un amarré n'a pas de corps ici
     */
    Company company(UUID leader, PilotableBody body) {
        Company company = Company.none();
        List<UUID> reached = new ArrayList<>(List.of(leader));
        for (int i = 0; i < reached.size(); i++) {
            UUID from = reached.get(i);
            PilotableBody holder = i == 0 ? body : company.followers().get(from);
            for (BodyLink link : linksOf(from, holder)) {
                UUID other = link.otherVessel().orElse(null);
                if (other == null || reached.contains(other) || company.stays().contains(other)
                        || fleet.get(other).isEmpty()) {
                    continue;
                }
                // Une épave ne suit personne : son engin n'est pas à elle, et un passage l'attendrait pour toujours.
                if (isWreck(other)) {
                    company.stays().add(other);
                    continue;
                }
                VesselTowEvent event = new VesselTowEvent(view(require(other)), view(require(leader)),
                        SpaceConfig.DOCKED_MOVE_TOGETHER.get());
                ModCalls.publish(event);
                if (!event.follows()) {
                    company.stays().add(other);
                    continue;
                }
                company.followers().put(other, pilotable(other).orElseThrow(
                        () -> unreachable("the vessel " + other + " docked to it has no body here")));
                reached.add(other);
            }
        }
        return company;
    }

    /** Les amarrés de proche en proche, sans passer par ceux qui restent et sans rien demander à personne. */
    Set<UUID> docked(UUID leader, PilotableBody body, Set<UUID> stays) {
        List<UUID> reached = new ArrayList<>(List.of(leader));
        for (int i = 0; i < reached.size(); i++) {
            PilotableBody holder = i == 0 ? body : pilotable(reached.get(i)).orElse(null);
            if (holder == null) {
                continue;
            }
            for (BodyLink link : linksOf(reached.get(i), holder)) {
                link.otherVessel().filter(other -> !reached.contains(other) && !stays.contains(other)
                        && fleet.get(other).isPresent()).ifPresent(reached::add);
            }
        }
        return new HashSet<>(reached.subList(1, reached.size()));
    }

    /**
     * Défait, avant un déplacement dans le même monde, ce qui retient l'ensemble à ce qui ne suit pas : un bloc, un
     * amarré qui reste. Tous les accords sont demandés avant de rien défaire.
     */
    private void untie(UUID leader, PilotableBody body, Company company) {
        Map<UUID, PilotableBody> members = new LinkedHashMap<>();
        members.put(leader, body);
        members.putAll(company.followers());
        List<Runnable> gestures = new ArrayList<>();
        members.forEach((id, holder) -> {
            for (BodyLink link : linksOf(id, holder)) {
                if (link.anchor().isEmpty() && link.otherVessel().filter(company.stays()::contains).isEmpty()) {
                    continue;
                }
                if (!ModCalls.accepted(new VesselUndockEvent(view(require(id)), link, null))) {
                    throw Convert.refused(Refused.Reason.BUSY, "a link of vessel " + id + " may not be undone");
                }
                gestures.add(() -> {
                    ModCalls.tell("undock of vessel " + id, () -> acting(() -> holder.undock(link.socket())));
                    unlinked(id, link);
                });
            }
        });
        gestures.forEach(Runnable::run);
    }

    /** Où chacun de ceux qu'on emmène sera quand le meneur ira de {@code from} à {@code to}. */
    private Map<UUID, WorldPos> places(Company company, WorldPos from, WorldPos to) {
        Map<UUID, WorldPos> places = new LinkedHashMap<>();
        company.followers().forEach((id, body) -> {
            WorldPos now = ModCalls.ask("body of vessel " + id, null, body::location);
            if (now != null) {
                places.put(id, Passages.beside(now, from, to));
            }
        });
        return places;
    }

    /** Dit aux mods où chacun de ceux qu'on emmène va être, avant que rien ne bouge. */
    private void announce(VesselState next, Map<UUID, WorldPos> places, WorldPos leader) {
        places.forEach((id, at) -> ModCalls.publish(new VesselPlaceEvent(view(require(id)),
                Passages.follow(next, at, at.position().minus(leader.position())))));
    }

    /** Ceux qu'on emmène rejoignent leur place, et prennent l'état qui va avec celui du meneur. */
    private void followed(Company company, VesselState next, Map<UUID, WorldPos> places, WorldPos leader) {
        places.forEach((id, at) -> {
            FleetVessel record = fleet.get(id).orElse(null);
            PilotableBody body = company.followers().get(id);
            if (record == null) {
                return;
            }
            settle(body, at);
            VesselState state = Passages.follow(next, at, at.position().minus(leader.position()));
            if (state instanceof VesselState.Flying || state instanceof VesselState.Landed) {
                body.unhold(Passages.HELD);
            } else {
                body.hold(Passages.HELD);
            }
            FleetVessel changed = record.withState(state);
            fleet.update(changed.bodyLink().map(link -> changed.withBody(link.moved(at))).orElse(changed));
            travelPlace(id, at);
            space.flights().expect(id);
        });
    }

    /**
     * Mène à sa place un engin emmené que le moteur physique n'a pas déjà emmené : AxionEngine emmène ce qui est attaché,
     * le corps d'un mod n'a pas à le faire.
     */
    void settle(PilotableBody body, WorldPos at) {
        WorldPos now = ModCalls.ask("body of a docked vessel", null, body::location);
        if (now != null && now.dimension().equals(at.dimension())
                && now.position().minus(at.position()).length() > SETTLED) {
            moveInZone(body, at, false);
        }
    }

    /** Refuse de toucher à un véhicule dont l'engin est entre deux mondes. */
    private void settled(UUID id) {
        if (space.passages().passing(id)) {
            throw Convert.refused(Refused.Reason.BUSY, "vessel " + id + " is changing world");
        }
    }

    @Override
    public Vessel abort(UUID id) {
        FleetVessel vessel = require(id);
        if (!(vessel.state() instanceof VesselState.Travelling leg)) {
            return view(vessel);
        }
        settled(id);
        return place(vessel, adrift(vessel, leg));
    }

    /** Un choc arrête ce trajet : le véhicule est libre, sur cette route. */
    void interrupt(UUID id, VesselState.Free there) {
        FleetVessel vessel = require(id);
        settled(id);
        place(vessel, there);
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
    public Vessel enter(UUID id, VesselState.Custom state) {
        return place(require(id), Objects.requireNonNull(state, "state"));
    }

    @Override
    public Vessel land(UUID id, Id body, Id surface, WorldPos at) {
        FleetVessel vessel = require(id);
        VesselState next = new VesselState.Landed(body, surface, at);
        check(next);
        return place(vessel, next);
    }

    private Vessel place(FleetVessel vessel, VesselState next) {
        settled(vessel.id());
        if (keepsBody(vessel.id())) {
            return view(move(vessel, next));
        }
        ModCalls.publish(new VesselPlaceEvent(view(vessel), next));
        release(vessel.id());
        fleet.update(require(vessel.id()).withState(next));
        embody(vessel.id());
        return view(require(vessel.id()));
    }

    /**
     * Un véhicule à corps qui dure emmène son corps : posé, là où on le pose ; à l'arrêt ou libre, immobilisé dans la
     * zone de vol du système de sa place.
     */
    private FleetVessel move(FleetVessel vessel, VesselState next) {
        UUID id = vessel.id();
        PilotableBody body = pilotable(id)
                .orElseThrow(() -> unreachable("the body of vessel " + id + " cannot follow it to " + next));
        if (next instanceof VesselState.Landed landed) {
            WorldPos left = body.location();
            boolean sameWorld = left.dimension().equals(landed.at().dimension());
            Company company = sameWorld ? company(id, body) : Company.none();
            Map<UUID, WorldPos> places = places(company, left, landed.at());
            ModCalls.publish(new VesselPlaceEvent(view(vessel), next));
            if (sameWorld) {
                announce(next, places, landed.at());
                untie(id, body, company);
            }
            if (!sameWorld) {
                passTo(require(id), next, landed.at().dimension(), landed.at(), unused -> Vec3d.ZERO, false, false, () -> {
                });
                return require(id);
            }
            // Une région qui retient les siens ne doit pas rappeler ceux que le véhicule emmène.
            ModCalls.tell("riders of vessel " + id, () -> carriedAway(riders(body)));
            acting(() -> body.moveTo(landed.at(), false));
            body.unhold(Passages.HELD);
            followed(company, next, places, landed.at());
            FleetVessel current = require(id).withState(next);
            return fleet.update(current.bodyLink().map(link -> current.withBody(link.moved(landed.at())))
                    .orElse(current));
        }
        Pose there = Flight.pose(vessel.withState(next), context(now()), types.motions(), space.places()::leg)
                .orElseThrow(() -> unreachable("the body of vessel " + id + " cannot follow it: " + next
                        + " has no place"));
        FlightZone zone = zoneFor(there).orElseThrow(() -> unreachable("the body of vessel " + id
                + " cannot follow it: no flight zone in the system " + there.position().system()));
        ModCalls.publish(new VesselPlaceEvent(view(vessel), next));
        return intoZone(require(id), next, zone);
    }

    @Override
    public Vessel fly(UUID id, Ref around, Vec3d offset) {
        onServerThread();
        FleetVessel vessel = require(id);
        Objects.requireNonNull(around, "around");
        Objects.requireNonNull(offset, "offset");
        if (view(vessel).wrecked()) {
            throw Convert.refused(Refused.Reason.WRECKED, "vessel " + id + " is a wreck: repair it first");
        }
        if (vessel.state() instanceof VesselState.Travelling) {
            throw Convert.refused(Refused.Reason.BUSY, "vessel " + id + " is travelling: abort first");
        }
        settled(id);
        Pose centre = context(now()).poseOf(around)
                .orElseThrow(() -> unreachable(around + " has no pose"));
        FlightZone zone = space.flights().zoneOf(centre.position().system()).orElseThrow(
                () -> unreachable("no flight zone for the system " + centre.position().system()));
        boolean flying = vessel.state() instanceof VesselState.Flying there
                && there.at().dimension().equals(zone.dimension());
        VesselState.Flying next;
        PilotableBody craft = null;
        if (vessel.state() instanceof VesselState.Flying there && flying) {
            next = new VesselState.Flying(around, offset, there.orientation(), there.velocity(), there.at());
        } else {
            craft = pilotable(id).orElse(null);
            if (craft == null && keepsBody(id)) {
                throw unreachable("the body of vessel " + id + " cannot reach the flight zone");
            }
            Quat orientation = pose(vessel, context(now())).map(Pose::orientation).orElse(Quat.IDENTITY);
            WorldPos at = freePlace(zone, orientation);
            next = new VesselState.Flying(around, offset, orientation, Vec3d.ZERO, at);
        }
        boolean inZone = craft != null && craft.location().dimension().equals(zone.dimension());
        // Déjà dans la zone, en vol ou non : ses amarrés y sont avec lui.
        PilotableBody held = craft != null ? (inZone ? craft : null) : flying ? pilotable(id).orElse(null) : null;
        Company company = held == null ? Company.none() : company(id, held);
        WorldPos left = held == null ? next.at() : held.location();
        WorldPos arrival = held != null && craft == null ? left : next.at();
        Map<UUID, WorldPos> places = places(company, left, arrival);
        ModCalls.publish(new VesselPlaceEvent(view(vessel), next));
        if (held != null) {
            announce(next, places, arrival);
            untie(id, held, company);
        }
        if (craft != null && !inZone) {
            space.flights().expect(id);
            passTo(require(id), next, zone.dimension(), next.at(), unused -> Vec3d.ZERO, true, false, () -> {
            });
            return view(require(id));
        }
        if (craft != null) {
            moveInZone(craft, next.at(), false);
            craft.unhold(Passages.HELD);
        } else if (!flying) {
            release(id);
        }
        followed(company, next, places, arrival);
        FleetVessel current = require(id).withState(next);
        fleet.update(current.bodyLink().isPresent() && craft != null
                ? current.withBody(current.bodyLink().get().moved(next.at())) : current);
        space.flights().expect(id);
        embody(id);
        return view(require(id));
    }

    // Vol

    /** Les véhicules en vol. */
    List<FleetVessel> flying() {
        return fleet.all().stream().filter(vessel -> vessel.state() instanceof VesselState.Flying).toList();
    }

    /** Le véhicule en vol de l'équipage duquel est cette entité. */
    Optional<FleetVessel> flyingWith(UUID entity) {
        return fleet.vesselOf(entity).filter(vessel -> vessel.state() instanceof VesselState.Flying);
    }

    /** Écrit l'état en vol s'il a changé. */
    void flightState(UUID id, VesselState.Flying state) {
        fleet.get(id).filter(vessel -> !vessel.state().equals(state))
                .ifPresent(vessel -> fleet.update(vessel.withState(state)));
    }

    /** Déplace un engin dans la zone de vol, ceux qu'il porte avec lui. */
    void moveInZone(PilotableBody body, WorldPos at) {
        moveInZone(body, at, true);
    }

    void moveInZone(PilotableBody body, WorldPos at, boolean keepMotion) {
        // Une région qui retient les siens ne doit pas rappeler ceux que le véhicule emmène.
        ModCalls.tell("riders of a flying vessel", () -> carriedAway(riders(body)));
        acting(() -> body.moveTo(at, keepMotion));
    }

    /** Vrai tant qu'on attend que ce joueur, revenu, retrouve son siège. */
    boolean reseating(UUID player) {
        return reseating.containsKey(player);
    }

    /** Rassoit un équipier à un siège dès que possible. */
    void seatAgain(UUID id, UUID player) {
        toSeat.put(player, id);
        seat(player);
    }

    @Override
    public void drive(UUID id, Pose pose) {
        place(id, pose, null);
    }

    @Override
    public void drive(UUID id, Pose pose, Displacement how) {
        place(id, pose, Objects.requireNonNull(how, "how"));
    }

    private void place(UUID id, Pose pose, @Nullable Displacement how) {
        require(id);
        Objects.requireNonNull(pose, "pose");
        space.collisions().placing(Ref.vessel(id), how, () -> Convert.refusing(() -> fleet.drive(id, pose)));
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
                || space.atmospheres().entering(id) || space.passages().passing(id)
                || space.passages().blocked(id)) {
            return;
        }
        Embodiment link = vessel.bodyLink().orElse(null);
        if (keepsBody(id) && pilotable(id).isEmpty() && link != null
                && space.flights().isZone(link.at().dimension())) {
            // Son engin attend dans des chunks qui dorment : on les réveille avant de le faire arriver.
            space.passages().load(link.at());
            return;
        }
        boolean carried = inZone(id);
        if (lost(vessel, leg)) {
            fleet.update(vessel.withState(adrift(vessel, leg)));
        } else if (leg.to().asSurface().filter(point -> space.surfaces().awaiting(point.body(), point.surface()))
                .isPresent()) {
            // Le monde de la surface se prépare : le trajet attend, le véhicule n'est pas laissé à côté.
            return;
        } else if (leg.to().asSurface().isPresent() && carried) {
            space.atmospheres().land(view(vessel), leg);
        } else if (leg.to().asSurface().isPresent()) {
            space.atmospheres().enter(view(vessel), leg);
        } else if (carried) {
            arriveFlying(vessel, leg);
        } else {
            arrived(id, new VesselState.Parked(leg.to()), leg.to());
        }
    }

    /** Un engin parti avec son véhicule arrive en vol à la place de la destination. */
    private void arriveFlying(FleetVessel vessel, VesselState.Travelling leg) {
        UUID id = vessel.id();
        PilotableBody body = pilotable(id).orElseThrow();
        SpaceContext context = context(now());
        Pose to = context.poseOf(leg.to()).orElse(null);
        FlightZone zone = to == null ? null : zoneFor(to).orElse(null);
        if (zone == null) {
            // Aucune zone là où il arrive : l'engin reste immobilisé, le véhicule est à la destination.
            arrived(id, new VesselState.Parked(leg.to()), leg.to());
            return;
        }
        WorldPos now = body.location();
        boolean there = now.dimension().equals(zone.dimension());
        WorldPos at = there ? now : freePlace(zone, now.orientation());
        Ref around = space.flights().frame(to.position(), zone, now());
        Vec3d offset = context.poseOf(around).map(centre -> to.position().relativeTo(centre.position()))
                .orElse(Vec3d.ZERO);
        VesselState.Flying flying = new VesselState.Flying(around, offset, now.orientation(), Vec3d.ZERO, at);
        if (there) {
            body.unhold(Passages.HELD);
            arrived(id, flying, leg.to());
            return;
        }
        passTo(vessel, flying, zone.dimension(), at, unused -> Vec3d.ZERO, false, true, () -> landedFrom(id, leg.to()));
    }

    /** Un passage vers une surface vient d'aboutir : le véhicule y a déjà son état. */
    void landedFrom(UUID id, Destination to) {
        fleet.get(id).ifPresent(vessel -> arrived(id, vessel.state(), to));
    }

    /** Termine un trajet : à l'arrêt ou dans le monde, puis les mods sont prévenus. */
    void arrived(UUID id, VesselState state, Destination at) {
        travelPlaces.remove(id);
        FleetVessel vessel = fleet.get(id).orElse(null);
        // Perdu pendant son passage : une épave n'arrive pas.
        if (vessel == null || isWreck(id)) {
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

    // Passages

    Optional<FleetVessel> record(UUID id) {
        return fleet.get(id);
    }

    /** Combien de véhicules et de passages ne se lisent pas : on ne sait pas à quoi ils tiennent. */
    int unreadable() {
        return fleet.unreadable();
    }

    Collection<FleetVessel> records() {
        return fleet.all();
    }

    void setState(UUID id, VesselState state) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return;
        }
        // Une épave ne voyage pas : elle dérive d'où elle en est.
        VesselState next = state instanceof VesselState.Travelling leg && isWreck(id)
                ? adrift(vessel.withState(leg), leg) : state;
        if (!vessel.state().equals(next)) {
            fleet.update(vessel.withState(next));
        }
    }

    Optional<Passage> passageNote(UUID id) {
        return fleet.passage(id);
    }

    Map<UUID, Passage> passageNotes() {
        return fleet.passages();
    }

    /** Écrite sur le disque avant que l'engin ne bouge. */
    void notePassage(UUID id, Passage note) {
        fleet.note(id, note);
        space.simulation().store().flush();
    }

    void noteConvoy(UUID leader, Convoy convoy) {
        fleet.convoy(leader, convoy);
        space.simulation().store().flush();
    }

    Map<UUID, Convoy> convoys() {
        return fleet.convoys();
    }

    void clearPassage(UUID id) {
        if (fleet.passage(id).isPresent()) {
            fleet.clearPassage(id);
            space.simulation().store().flush();
        }
    }

    /** Ce corps, arrivé dans un autre monde, est désormais celui du véhicule ; celui d'une épave n'est plus à personne. */
    void adopt(UUID id, PilotableBody raw) {
        if (isWreck(id)) {
            FleetVessel wreck = require(id);
            Embodiment link = wreck.embodiment();
            if (link.leftBehind()) {
                link = new Embodiment(link.provider(), raw.key().orElse(null), raw.location(), true);
                fleet.update(wreck.withBody(link));
            }
            letGo(id, link, raw);
            return;
        }
        PilotableBody body = decorated(id, raw);
        setBody(id, body);
        missing.remove(id);
        lost.remove(id);
        fleet.get(id).ifPresent(vessel -> vessel.bodyLink().ifPresent(link -> fleet.update(vessel.withBody(
                new Embodiment(link.provider(), body.key().orElse(null), body.location(), false)))));
    }

    /** Retire le corps qui ne dure pas et en demande un là où est maintenant le véhicule. */
    void rebody(UUID id) {
        discard(id);
        embody(id);
    }

    /** Rassoit un équipier à ce siège dès que l'engin est là avec ses sièges. */
    void wantSeat(UUID id, UUID entity, String seat) {
        wishes.put(entity, new Wish(seat, space.server().getTickCount() + SpaceConfig.RESEAT_SECONDS.get() * 20));
        toSeat.put(entity, id);
    }

    /** Qui était parti et dont l'engin a changé de monde est ramené auprès de lui. */
    private void bringBack() {
        for (UUID player : List.copyOf(left.keySet())) {
            ServerPlayer present = space.server().getPlayerList().getPlayer(player);
            FleetVessel vessel = fleet.vesselOf(player).orElse(null);
            if (present == null || vessel == null || vessel.bodyLink().isEmpty() && !bodies.containsKey(vessel.id())) {
                left.remove(player);
                continue;
            }
            PilotableBody body = pilotable(vessel.id()).orElse(null);
            if (space.passages().passing(vessel.id()) || body == null) {
                if (body == null) {
                    vessel.bodyLink().ifPresent(link -> space.passages().load(link.at()));
                }
                continue;
            }
            String seat = left.remove(player);
            WorldPos at = body.location();
            ServerLevel level = Convert.level(space.server(), at.dimension());
            if (level == null || present.serverLevel() == level) {
                continue;
            }
            Transits.unbound(present);
            present.stopRiding();
            present.teleportTo(level, at.position().x(), at.position().y() + 1, at.position().z(), present.getYRot(),
                    present.getXRot());
            present.resetFallDistance();
            if (!seat.isEmpty()) {
                wantSeat(vessel.id(), player, seat);
            }
        }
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
        if (!fleet.board(id, entity.getUUID(), role, capacity)) {
            return false;
        }
        toSeat.put(entity.getUUID(), id);
        seat(entity.getUUID());
        return true;
    }

    private static Optional<CrewMember> member(FleetVessel vessel, UUID entity) {
        return vessel.crew().stream().filter(member -> member.entity().equals(entity)).findFirst();
    }

    @Override
    public void leave(UUID id, UUID entity) {
        FleetVessel vessel = require(id);
        if (member(vessel, entity).isEmpty()) {
            return;
        }
        Entity present = Convert.entity(space.server(), entity);
        ModCalls.publish(new VesselLeaveEvent(view(vessel), entity, present, false));
        fleet.leave(id, entity);
        unseat(id, entity, present);
    }

    /** La descente a lieu quoi qu'il arrive : véhicule retiré ou détruit, entité disparue, siège déjà quitté. */
    void forceLeave(UUID id, UUID member, @Nullable Entity entity) {
        fleet.get(id).ifPresent(vessel -> forceLeave(view(vessel), member, entity));
    }

    /** @param vessel le véhicule tel qu'on le connaît : il peut ne plus être dans la flotte */
    private void forceLeave(Vessel vessel, UUID member, @Nullable Entity entity) {
        UUID id = vessel.id();
        ModCalls.accepted(new VesselLeaveEvent(vessel, member, entity, true));
        if (fleet.get(id).isPresent()) {
            fleet.leave(id, member);
        }
        unseat(id, member, entity);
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
    public Vessel retype(UUID id, Id type) {
        onServerThread();
        FleetVessel vessel = require(id);
        if (types.vesselTypes.get(Objects.requireNonNull(type, "type")).isEmpty()) {
            throw new IllegalArgumentException("unknown vessel type " + type);
        }
        return view(fleet.update(vessel.withType(type)));
    }

    @Override
    public Vessel repair(UUID id) {
        FleetVessel vessel = require(id);
        Embodiment link = vessel.embodiment();
        // Sain, mais son monde ou son mod a disparu : on l'attend, puis on lui en fait un neuf, puisqu'on le demande.
        boolean stranded = link != null && !link.wrecked() && !lost.contains(id) && absent(link);
        if (link == null || !link.wrecked() && !lost.contains(id) && !stranded) {
            space.integrity().mend(Ref.vessel(id));
            return view(vessel);
        }
        CachedStore store = space.simulation().store();
        store.batch(false, () -> {
            if (stranded) {
                fleet.update(vessel.withBody(link.claim()));
            } else if (link.leftBehind()) {
                fleet.update(standing(vessel.withBody(link.claim()), link.at()));
            } else {
                startAnew(vessel, link);
            }
            // Sinon le premier coup en referait une épave.
            space.integrity().mend(Ref.vessel(id));
            // Un corps ne se reprend ni ne se refait tant que la réparation n'est pas acquise.
            store.afterCommit(() -> renew(id));
        });
        return view(require(id));
    }

    /** Le prochain corps de ce véhicule sera un neuf : l'ancien, s'il reparaît, n'est plus le sien. */
    private void startAnew(FleetVessel vessel, Embodiment link) {
        giveUp(vessel, link);
        bodiless(vessel);
    }

    /** Ce véhicule n'a plus de corps, et le prochain sera un remplaçant. */
    private void bodiless(FleetVessel vessel) {
        fleet.update(vessel.withBody(null));
        if (repaired.add(vessel.id())) {
            space.simulation().store().onRollback(() -> repaired.remove(vessel.id()));
        }
    }

    /**
     * Un véhicule réparé reprend l'engin que son épave avait laissé, ou en reçoit un neuf s'il n'en reste pas. Réparé
     * plusieurs fois dans un lot, il n'en reçoit qu'un.
     */
    private void renew(UUID id) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        // Retiré, ou de nouveau perdu, avant la fin du lot.
        if (vessel == null || isWreck(id)) {
            return;
        }
        if (vessel.embodiment() == null) {
            if (repaired.contains(id)) {
                letGo(id, null, bodies.get(id));
                embody(id);
            }
        } else if (vessel.embodiment().claimed()) {
            VesselBody body = bodies.get(id);
            if (body != null && valid(body)) {
                // Perdu et réparé dans le même lot : il ne l'a jamais lâché.
                settled(fleet.get(id).orElse(vessel));
            } else {
                forget(id);
                embody(id);
                fleet.get(id).map(FleetVessel::embodiment).filter(Embodiment::claimed).ifPresent(link -> EriniumSpace.LOGGER
                        .info("Vessel {} is repaired: its craft is not there, it is waited for in {} at {}", id,
                                link.at().dimension(), block(link.at())));
            }
        }
    }

    /** Ce véhicule réparé a repris son corps : il n'a plus à l'attendre. */
    private FleetVessel settled(FleetVessel vessel) {
        Embodiment link = vessel.embodiment();
        return link == null || !link.claimed() || fleet.get(vessel.id()).isEmpty() ? vessel
                : fleet.update(vessel.withBody(link.withWrecked(false)));
    }

    /**
     * Ce véhicule, dont l'engin est là : posé dans ce monde si c'est celui d'une surface. Mené dans une zone de vol par
     * quelqu'un d'autre, on ne sait où dans l'espace, il dérive d'où il était.
     */
    private FleetVessel standing(FleetVessel vessel, WorldPos at) {
        VesselState state = vessel.state();
        VesselState there = grounded(state, at);
        if (there != state) {
            return vessel.withState(there);
        }
        WorldPos before = state instanceof VesselState.Landed landed ? landed.at()
                : state instanceof VesselState.Flying flying ? flying.at() : null;
        if (before == null || before.dimension().equals(at.dimension()) || !space.flights().isZone(at.dimension())) {
            return vessel;
        }
        return pose(vessel, context(now())).map(pose -> vessel.withState(new VesselState.Free(
                Flight.drift(space.universe().universe(), pose.position(), now())))).orElse(vessel);
    }

    /** L'état d'un véhicule dont le corps est là : posé, si ce monde est celui d'une surface ; sinon le même objet. */
    private VesselState grounded(VesselState state, WorldPos at) {
        if (state instanceof VesselState.Landed landed && landed.at().dimension().equals(at.dimension())) {
            return landed.at().equals(at) ? state : new VesselState.Landed(landed.body(), landed.surface(), at);
        }
        if (state instanceof VesselState.Flying flying && flying.at().dimension().equals(at.dimension())) {
            return state;
        }
        for (Body body : space.universe().universe().bodies()) {
            Optional<Surface> surface = body.surfaces().stream().filter(s -> Flight.holds(s, at)).findFirst();
            if (surface.isPresent()) {
                return new VesselState.Landed(body.id(), surface.get().id(), at);
            }
        }
        return state;
    }

    /**
     * Un véhicule réparé a repris l'engin de son épave, qui a pu être mené ailleurs et occupé : il est là où est cet engin,
     * et ceux qui y sont assis sont jugés comme s'ils y montaient.
     */
    private void reclaimed(UUID id, VesselBody body) {
        unjudged.add(id);
        WorldPos at = ModCalls.ask("body of vessel " + id, null, body::location);
        FleetVessel vessel = fleet.get(id).filter(now -> now.embodiment() != null && now.embodiment().claimed())
                .map(this::settled).orElse(null);
        if (at == null || vessel == null) {
            return;
        }
        FleetVessel there = standing(vessel, at);
        if (there.state() instanceof VesselState.Flying flying && body instanceof PilotableBody craft
                && flying.at().dimension().equals(at.dimension())) {
            // Ce qu'il a dérivé dans la zone pendant qu'on ne le menait plus est du chemin fait.
            double factor = ModCalls.ask("body of vessel " + id, 1.0, craft::distanceFactor);
            there = there.withState(new VesselState.Flying(flying.around(), FlightMath.advance(flying.offset(),
                    flying.at().position(), at.position(), factor, Double.MAX_VALUE), at.orientation(), flying.velocity(), at));
        }
        fleet.update(there.withBody(there.embodiment().moved(at)));
    }

    @Override
    public Vessel wreck(UUID id) {
        return wrecked(require(id), false);
    }

    @Override
    public boolean bodyDestroyed(UUID id, @Nullable UUID key) {
        onServerThread();
        FleetVessel vessel = fleet.get(Objects.requireNonNull(id, "id")).orElse(null);
        if (vessel != null && has(vessel, key)) {
            wrecked(vessel, true);
            return true;
        }
        // Une épave l'avait laissé, et sa fiche est partie : il n'occupe plus rien.
        if (vessel == null || key != null) {
            gone(key == null ? id : key);
        }
        return false;
    }

    private record Left(UUID key, WorldPos at, Optional<Id> heldBy, boolean loaded) implements LeftBody {
    }

    @Override
    public List<LeftBody> leftBodies() {
        onServerThread();
        List<LeftBody> all = new ArrayList<>();
        fleet.strays().forEach((key, stray) -> all.add(left(key, stray)));
        fleet.copies().forEach((key, copies) -> copies.values().forEach(copy -> all.add(left(key, copy))));
        // Le registre n'a pas d'ordre : sans cela, les pages d'une liste se mélangeraient d'une demande à l'autre.
        all.sort(Comparator.comparing(LeftBody::key).thenComparing(body -> body.at().dimension()));
        return List.copyOf(all);
    }

    private LeftBody left(UUID key, Stray stray) {
        return new Left(key, stray.at(), Optional.ofNullable(stray.heldBy()), there(key, stray.at().dimension()));
    }

    /** Vrai si ce corps que personne ne mène est là, dans ce monde. De celui d'un mod, seul son fournisseur peut le dire. */
    private boolean there(UUID key, Id world) {
        if (present(key, world).isPresent()) {
            return true;
        }
        ServerLevel level = Convert.level(space.server(), world);
        return level != null && types.bodyProviders.all().stream().anyMatch(provider -> ModCalls.askOften(
                "body provider " + provider.id(), false, () -> provider.loaded(key, level)));
    }

    /** {@return ce qu'on sait de ce corps que personne ne mène, dans ce monde} */
    private Optional<Stray> left(UUID key, Id dimension) {
        return fleet.stray(key).filter(stray -> stray.at().dimension().equals(dimension)).or(() -> fleet.copy(key, dimension));
    }

    @Override
    public boolean freeBody(UUID key, Id dimension) {
        onServerThread();
        Objects.requireNonNull(dimension, "dimension");
        Stray left = left(Objects.requireNonNull(key, "key"), dimension).orElse(null);
        if (left == null) {
            return false;
        }
        CachedStore store = space.simulation().store();
        store.batch(false, () -> {
            boolean copy = fleet.copy(key, dimension).isPresent();
            FleetVessel waiting = copy ? linked(key).filter(this::waits).orElse(null) : null;
            if (waiting != null) {
                // Il n'est pas là où ce véhicule le sait : c'est celui-ci qu'il reprendra. L'autre y est peut-être encore.
                WorldPos before = waiting.embodiment().at();
                fleet.update(waiting.withBody(waiting.embodiment().moved(left.at())));
                fleet.putCopy(key, new Stray(before, null));
            } else if (copy) {
                fleet.putCopy(key, new Stray(left.at(), null));
            } else {
                fleet.putAside(key, new Stray(left.at(), null));
            }
            store.afterCommit(() -> freed(key, dimension));
        });
        return true;
    }

    private void freed(UUID key, Id dimension) {
        EriniumSpace.LOGGER.info("Craft {} in {} is freed: nothing of the engine holds it any more", key, dimension);
        present(key, dimension).ifPresent(body -> {
            if (led(key, dimension)) {
                // Un véhicule l'a pris dans le même lot : ce qui le retient en trajet, c'est à son trajet de le lever.
                assured(body);
                return;
            }
            free(body);
            // Un véhicule qui attend celui-ci le reprend à sa prochaine recherche, et un second exemplaire n'est suivi par personne.
            if (fleet.copy(key, dimension).isEmpty()
                    && linked(key).map(holder -> holder.embodiment().wrecked()).orElse(true)) {
                loose.put(key, body);
            }
        });
        // Le moteur ne tient que les engins d'AxionEngine : les autres, c'est leur fournisseur, et rien ne dit lequel.
        types.bodyProviders.all().forEach(provider -> ModCalls.tell("body provider " + provider.id(),
                () -> provider.freed(key, dimension)));
    }

    /** Vrai si l'engin de cette clé qui est dans ce monde est celui qu'un véhicule mène en ce moment. */
    private boolean led(UUID key, Id world) {
        return linked(key).filter(holder -> !holder.embodiment().wrecked()).map(holder -> bodies.get(holder.id()))
                .filter(body -> valid(body) && in(body, world)).isPresent();
    }

    /** Vrai si ce véhicule attend son engin et qu'il n'est pas chargé là où on le sait : épave, réparé, ou introuvable. */
    private boolean waits(FleetVessel vessel) {
        Embodiment link = vessel.embodiment();
        return (link.leftBehind() || link.claimed() || lost.contains(vessel.id())) && link.provider().equals(AxionBridge.BODIES)
                && present(link.key(), link.at().dimension()).isEmpty();
    }

    @Override
    public boolean forgetBody(UUID key, Id dimension) {
        onServerThread();
        Objects.requireNonNull(dimension, "dimension");
        if (left(Objects.requireNonNull(key, "key"), dimension).isEmpty() || there(key, dimension)) {
            return false;
        }
        if (fleet.copy(key, dimension).isPresent()) {
            fleet.forgetCopy(key, dimension);
            return true;
        }
        VesselBody known = loose.get(key);
        // Le corps d'un mod qui vient de changer de monde : sa place n'est pas encore notée, mais il est là.
        if (known != null && valid(known)) {
            return false;
        }
        loose.remove(key);
        fleet.forget(key);
        return true;
    }

    /** {@return ce corps que personne ne mène, s'il est chargé dans ce monde} */
    private Optional<VesselBody> present(UUID handle, Id world) {
        VesselBody known = loose.get(handle);
        return known != null && valid(known) && in(known, world) ? Optional.of(known)
                : craft(handle, world).map(VesselBody.class::cast);
    }

    /** {@return l'engin d'AxionEngine de cette clé qui est dans ce monde, s'il est chargé} Un autre monde peut avoir le même. */
    private Optional<PilotableBody> craft(UUID key, Id world) {
        ServerLevel level = Convert.level(space.server(), world);
        return level == null ? Optional.empty() : AxionBridge.loose(level, key);
    }

    private static boolean in(VesselBody body, Id world) {
        WorldPos at = ModCalls.ask("body location", null, body::location);
        return at != null && at.dimension().equals(world);
    }

    /** Vrai si le corps qui dit cela de lui est celui de ce véhicule, ou celui qu'il a laissé en devenant une épave. */
    private boolean has(FleetVessel vessel, @Nullable UUID key) {
        Embodiment link = vessel.embodiment();
        if (link != null) {
            return (!link.wrecked() || link.leftBehind()) && Objects.equals(link.key(), key);
        }
        Maker maker = makers.get(vessel.id());
        return maker != null && Objects.equals(maker.key(), key);
    }

    /** Ce corps, que plus aucun véhicule n'avait, n'est plus dans aucun monde. */
    private void gone(UUID body) {
        if (fleet.stray(body).isPresent()) {
            loose.remove(body);
            fleet.forget(body);
        }
    }

    /**
     * Ce véhicule est une épave jusqu'à sa réparation, et personne n'y est retenu. Son trajet s'arrête là, sans que personne
     * puisse s'y opposer.
     *
     * @param gone vrai si son corps n'est plus : il n'aura rien à reprendre
     */
    private Vessel wrecked(FleetVessel vessel, boolean gone) {
        UUID id = vessel.id();
        Embodiment link = vessel.embodiment();
        if (link != null && link.wrecked()) {
            if (gone && link.leftBehind()) {
                loose.remove(link.handle(id));
                fleet.update(vessel.withBody(Embodiment.NOTHING_LEFT));
            }
            return view(require(id));
        }
        CachedStore store = space.simulation().store();
        store.batch(false, () -> {
            FleetVessel stopped = vessel.state() instanceof VesselState.Travelling leg
                    ? vessel.withState(adrift(vessel, leg)) : vessel;
            fleet.update(stopped.withBody(link == null || gone ? Embodiment.NOTHING_LEFT : link.withWrecked(true)));
            if (falling.add(id)) {
                store.onRollback(() -> falling.remove(id));
                store.afterCommit(() -> {
                    falling.remove(id);
                    fallen(id);
                });
            }
        });
        return view(require(id));
    }

    /** Ce corps n'est plus celui du véhicule : s'il reparaît, on ne le reprend ni ne le retire. */
    private void giveUp(FleetVessel vessel, Embodiment link) {
        UUID key = link.key();
        if (key == null) {
            return;
        }
        fleet.putAside(key, new Stray(link.at(), REPLACED));
        space.simulation().store().afterCommit(() -> provider(link.provider()).ifPresent(provider -> ModCalls.tell(
                "body provider " + provider.id(), () -> provider.replaced(view(vessel), key))));
    }

    /**
     * Ce véhicule ne mène plus ce corps. Un qui dure reste dans le monde avec tout ce qu'il porte, et ce que le moteur y
     * retenait est lâché ; l'autre n'était qu'une image, qui s'efface.
     *
     * @param link ce que l'épave retient de ce corps, {@code null} si ce n'en est pas une
     */
    private void letGo(UUID id, @Nullable Embodiment link, @Nullable VesselBody body) {
        forget(id);
        space.flights().letGo(id);
        if (body != null && image(id)) {
            ModCalls.tell("release of the body of vessel " + id, body::release);
        } else if (body != null) {
            free(body);
            if (link != null && link.leftBehind()) {
                loose.put(link.handle(id), body);
            }
        }
        // Redit détruit après la réparation, ce corps n'est plus celui du véhicule.
        makers.remove(id);
    }

    /** Lâche ce que le moteur retenait dans ce corps : il est à lui-même. */
    private void free(VesselBody body) {
        if (body instanceof PilotableBody craft && valid(craft)) {
            unhold(craft, Passages.HELD, Flights.UNMANNED, DUPLICATE, REPLACED);
        }
    }

    /** On sait à qui est ce corps : il n'est plus tenu dans le doute, ni pour avoir été remplacé. */
    private static void assured(VesselBody body) {
        if (body instanceof PilotableBody craft) {
            unhold(craft, DUPLICATE, REPLACED);
        }
    }

    private static void unhold(PilotableBody craft, Id... causes) {
        for (Id cause : causes) {
            ModCalls.tell("vessel body", () -> craft.unhold(cause));
        }
    }

    /** Vrai si le corps de ce véhicule n'est qu'une image : fait par un fournisseur dont les corps ne durent pas. */
    private boolean image(UUID id) {
        Maker maker = makers.get(id);
        return maker != null && !maker.lasting();
    }

    /** Oublie le corps d'un véhicule, sans le retirer du monde. Repris avant d'avoir été annoncé, il reste à annoncer. */
    private void forget(UUID id) {
        dropBody(id);
        missing.remove(id);
        lost.remove(id);
    }

    // Amarrage

    @Override
    public DockResult dock(UUID vessel, String socket, UUID other, String otherSocket, @Nullable ServerPlayer by) {
        onServerThread();
        Objects.requireNonNull(socket, "socket");
        Objects.requireNonNull(otherSocket, "otherSocket");
        FleetVessel first = require(vessel);
        FleetVessel second = require(other);
        if (vessel.equals(other)) {
            return DockResult.UNREACHABLE;
        }
        VesselBody mine = coupled(first);
        VesselBody there = coupled(second);
        if (mine == null || there == null) {
            return DockResult.NO_BODY;
        }
        if (!(mine instanceof PilotableBody body)) {
            return DockResult.REFUSED;
        }
        // Un véhicule qui change de monde n'a pas encore sa place : l'amarrer maintenant ne tiendrait pas.
        if (space.passages().passing(vessel) || space.passages().passing(other)) {
            return DockResult.REFUSED;
        }
        WorldPos here = ModCalls.ask("body location of vessel " + vessel, null, mine::location);
        WorldPos beyond = ModCalls.ask("body location of vessel " + other, null, there::location);
        if (here == null || beyond == null || !here.dimension().equals(beyond.dimension())) {
            return DockResult.UNREACHABLE;
        }
        double reach = SpaceConfig.DOCK_REACH.get();
        if (reach > 0 && here.position().minus(beyond.position()).length() > reach) {
            return DockResult.UNREACHABLE;
        }
        // AxionEngine juge l'attache (prises connues, compatibles et libres, ni cycle ni chaîne trop longue, aimant allumé) puis
        // demande aux écouteurs : c'est là que les mods sont interrogés, pour ne l'être que d'un amarrage qui peut avoir lieu.
        // Le corps d'un mod n'a pas cet écouteur : l'événement précède la demande à son corps.
        Docking asking = new Docking(vessel, socket, other, otherSocket, by);
        boolean engineBody = engine.isPresent() && first.embodiment() != null
                && first.embodiment().provider().equals(engine.get().id());
        if (!engineBody && !asking.ask()) {
            return DockResult.REFUSED;
        }
        DockResult[] result = {DockResult.REFUSED};
        docking = engineBody ? asking : null;
        try {
            ModCalls.tell("dock of vessel " + vessel, () -> acting(() -> {
                DockResult answered = body.dock(socket, there, otherSocket);
                result[0] = answered == null ? DockResult.REFUSED : answered;
            }));
        } finally {
            docking = null;
        }
        if (DockResult.DOCKED.equals(result[0])) {
            initiate(vessel, socket);
            watch(vessel);
            watch(other);
        }
        return result[0];
    }

    @Override
    public boolean undock(UUID vessel, String socket, @Nullable ServerPlayer by) {
        onServerThread();
        Objects.requireNonNull(socket, "socket");
        FleetVessel record = require(vessel);
        PilotableBody body = pilotable(vessel).orElse(null);
        BodyLink link = body == null ? null : linksOf(vessel, body).stream()
                .filter(one -> one.socket().equals(socket)).findFirst().orElse(null);
        if (link == null || !ModCalls.accepted(new VesselUndockEvent(view(record), link, by))) {
            return false;
        }
        boolean[] done = {false};
        ModCalls.tell("undock of vessel " + vessel, () -> acting(() -> done[0] = body.undock(socket)));
        if (done[0]) {
            unlinked(vessel, link);
        }
        return done[0];
    }

    @Override
    public List<BodyLink> links(UUID vessel) {
        onServerThread();
        require(vessel);
        return linksOf(vessel);
    }

    /** Ce qui tient aux prises de ce véhicule, ce que son corps en dit, et l'autre véhicule nommé quand on le connaît. */
    List<BodyLink> linksOf(UUID vessel) {
        return pilotable(vessel).map(body -> linksOf(vessel, body)).orElse(List.of());
    }

    List<BodyLink> linksOf(UUID vessel, PilotableBody body) {
        List<BodyLink> read = readLinks(vessel, body);
        return read == null ? List.of() : read;
    }

    /** Ce que le corps dit de ses attaches ; {@code null} s'il lève ou ne répond pas : ce n'est pas « aucune ». */
    @Nullable
    private List<BodyLink> readLinks(UUID vessel, PilotableBody body) {
        List<BodyLink> read = ModCalls.ask("links of vessel " + vessel, null, body::links);
        return read == null ? null : read.stream().map(this::named).toList();
    }

    /** {@code true} si ce véhicule a fait lui-même l'attache de cette prise (voir {@link #initiated}). */
    boolean initiated(UUID vessel, String socket) {
        return initiated.getOrDefault(vessel, Set.of()).contains(socket);
    }

    private void initiate(UUID vessel, String socket) {
        initiated.computeIfAbsent(vessel, id -> new HashSet<>()).add(socket);
    }

    private void forgetInitiator(UUID vessel, String socket) {
        Set<String> held = initiated.get(vessel);
        if (held != null) {
            held.remove(socket);
            if (held.isEmpty()) {
                initiated.remove(vessel);
            }
        }
    }

    /**
     * Le corps d'un mod dit l'autre corps, pas l'autre véhicule : la flotte sait lequel c'est, même si ce corps n'est
     * pas chargé.
     */
    private BodyLink named(BodyLink link) {
        if (link.otherVessel().isPresent() || link.otherBody().isEmpty()) {
            return link;
        }
        Optional<UUID> other = linked(link.otherBody().get()).map(FleetVessel::id);
        return other.isEmpty() ? link : BodyLink.builder(link.socket()).otherVessel(other.get())
                .otherBody(link.otherBody().get()).otherSocket(link.otherSocket()).anchor(link.anchor().orElse(null))
                .build();
    }

    /** Le corps d'un véhicule pour l'amarrer : celui qui est là, sauf épave. */
    @Nullable
    private VesselBody coupled(FleetVessel vessel) {
        Embodiment link = vessel.embodiment();
        VesselBody body = bodies.get(vessel.id());
        return body != null && valid(body) && (link == null || !link.wrecked()) ? body : null;
    }

    /** Retient ce qui tient à ce véhicule, sans le dire à personne : l'appelant le sait déjà. */
    private void watch(UUID vessel) {
        Map<String, BodyLink> now = new LinkedHashMap<>();
        linksOf(vessel).forEach(link -> now.put(link.socket(), link));
        if (now.isEmpty()) {
            known.remove(vessel);
        } else {
            known.put(vessel, now);
        }
    }

    /** Retient ce qui tient à cette prise, sans le dire à personne. */
    private void remember(UUID vessel, String socket) {
        linksOf(vessel).stream().filter(link -> link.socket().equals(socket)).findFirst()
                .ifPresent(link -> known.computeIfAbsent(vessel, id -> new LinkedHashMap<>()).put(socket, link));
    }

    /** Un amarrage de moins pour les deux véhicules, que l'appelant a défait lui-même. */
    void unlinked(UUID vessel, BodyLink link) {
        forgetLink(vessel, link.socket());
        link.otherVessel().ifPresent(other -> forgetLink(other, link.otherSocket()));
    }

    /**
     * Un amarrage de nouveau pour les deux véhicules, que l'appelant a refait lui-même (un passage entre deux mondes qui
     * n'a pas eu lieu, après {@link #unlinked}). Il est dit rétabli à chacun, comme après un rechargement : ceux qui l'ont
     * entendu défaire (VesselUndockEvent) apprennent qu'il est revenu.
     *
     * @param byOther vrai si l'attache a été refaite depuis l'autre bout
     */
    void relinked(UUID vessel, BodyLink link, boolean byOther) {
        UUID other = link.otherVessel().orElse(null);
        if (byOther && other != null) {
            initiate(other, link.otherSocket());
        } else {
            initiate(vessel, link.socket());
        }
        watch(vessel);
        BodyLink there = null;
        if (other != null) {
            watch(other);
            there = known.getOrDefault(other, Map.of()).get(link.otherSocket());
            if (there == null) {
                there = BodyLink.builder(link.otherSocket()).otherVessel(vessel).otherSocket(link.socket()).build();
            }
        }
        restored(vessel, link);
        if (other != null) {
            restored(other, there);
        }
    }

    private void restored(UUID id, BodyLink link) {
        fleet.get(id).ifPresent(vessel -> ModCalls.tell("restored link of vessel " + id,
                () -> ModCalls.accepted(new VesselLinkEvent.Restored(view(vessel), link))));
    }

    /** Ne retient plus cette prise comme vue, mais garde qui l'a faite : l'attache existe toujours. */
    private void forgetLinkOnly(UUID vessel, String socket) {
        Map<String, BodyLink> held = known.get(vessel);
        if (held != null) {
            held.remove(socket);
        }
    }

    private void forgetLink(UUID vessel, String socket) {
        Map<String, BodyLink> held = known.get(vessel);
        if (held != null) {
            held.remove(socket);
        }
        forgetInitiator(vessel, socket);
    }

    /**
     * Relit ce qui tient aux véhicules : un amarrage qu'on n'avait pas vu est un amarrage rétabli, au chargement des
     * corps ou après un redémarrage.
     */
    @Temporary(until = "AxionEngine D6 (signal d'amarrage rétabli)",
            reason = "AxionEngine says nothing when it restores an attachment after a reload: the links are read back every few ticks")
    private void watchLinks() {
        // Le réglage se compte en ticks du serveur : tickBodies n'est appelé que tous les dix ticks, le compter en appels
        // le multipliait par dix.
        int tick = space.server().getTickCount();
        if (tick - watched < SpaceConfig.LINK_WATCH_TICKS.get()) {
            return;
        }
        watched = tick;
        known.keySet().removeIf(id -> pilotable(id).isEmpty());
        for (UUID id : List.copyOf(bodies.keySet())) {
            FleetVessel vessel = fleet.get(id).orElse(null);
            PilotableBody body = pilotable(id).orElse(null);
            if (vessel == null || body == null || space.passages().passing(id)) {
                continue;
            }
            List<BodyLink> read = readLinks(id, body);
            if (read == null) {
                // Un corps qui lève n'a pas pour autant défait ses amarrages : ne rien lire, ne rien conclure.
                continue;
            }
            // Ce qu'on parcourt n'est pas ce qu'on retient : un mod qui défait un amarrage dans son écouteur modifie la
            // seconde carte, celle du service, jamais la première.
            Map<String, BodyLink> now = new LinkedHashMap<>();
            read.forEach(link -> now.put(link.socket(), link));
            Map<String, BodyLink> before = known.getOrDefault(id, Map.of());
            if (now.isEmpty()) {
                known.remove(id);
            } else {
                known.put(id, new LinkedHashMap<>(now));
            }
            new LinkedHashMap<>(now).forEach((socket, link) -> {
                if (!before.containsKey(socket)) {
                    ModCalls.tell("restored link of vessel " + id,
                            () -> ModCalls.accepted(new VesselLinkEvent.Restored(view(vessel), link)));
                }
            });
        }
    }

    /** Ce qu'AxionEngine fait des amarrages par un geste ou pour un autre mod, jugé comme ce que le moteur fait. */
    private final class Links implements LinkRules {
        @Override
        public boolean awaitsOwnAttach() {
            return docking != null;
        }

        @Override
        public String mayInteract(UUID vessel, ServerPlayer player, String action) {
            if (acting || fleet.get(vessel).isEmpty()) {
                return null;
            }
            return mayCommand(player, vessel) ? null : "eriniumspace.dock.not_allowed";
        }

        @Override
        public boolean mayAttach(Optional<UUID> vessel, Optional<UUID> other, String socket, String otherSocket,
                @Nullable ServerPlayer by) {
            FleetVessel first = vessel.flatMap(fleet::get).orElse(null);
            FleetVessel second = other.flatMap(fleet::get).orElse(null);
            Docking pending = docking;
            if (pending != null && pending.matches(vessel, other, socket, otherSocket)) {
                // Notre propre appel de dock : AxionEngine a jugé l'attache possible, les mods ont leur mot.
                return pending.ask();
            }
            if (acting) {
                return true;
            }
            for (FleetVessel each : Arrays.asList(first, second)) {
                if (by != null && each != null && !mayCommand(by, each.id())) {
                    return false;
                }
            }
            return first == null || second == null
                    || ModCalls.accepted(new VesselDockEvent(view(first), socket, view(second), otherSocket, by));
        }
    }

    /** Ce que demande un appel de {@code dock} dont le corps est celui d'AxionEngine : l'événement, une seule fois. */
    private final class Docking {
        private final UUID vessel;
        private final String socket;
        private final UUID other;
        private final String otherSocket;
        @Nullable
        private final ServerPlayer by;

        Docking(UUID vessel, String socket, UUID other, String otherSocket, @Nullable ServerPlayer by) {
            this.vessel = vessel;
            this.socket = socket;
            this.other = other;
            this.otherSocket = otherSocket;
            this.by = by;
        }

        boolean matches(Optional<UUID> first, Optional<UUID> second, String from, String to) {
            return first.equals(Optional.of(vessel)) && second.equals(Optional.of(other)) && from.equals(socket)
                    && to.equals(otherSocket);
        }

        boolean ask() {
            return ModCalls.accepted(new VesselDockEvent(view(require(vessel)), socket, view(require(other)), otherSocket, by));
        }
    }

    @Override
    public void remove(UUID id) {
        onServerThread();
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return;
        }
        ModCalls.publish(new VesselRemoveEvent(view(vessel)));
        FleetVessel last = require(id);
        Vessel before = view(last);
        CachedStore store = space.simulation().store();
        if (store.inBatch()) {
            // Rien du monde ne se défait : tant que le lot peut être abandonné, seule la fiche s'en va.
            space.integrity().leaving(Ref.vessel(id), () -> fleet.remove(id));
            store.afterCommit(() -> leaveWorld(before, last));
        } else {
            leaveWorld(before, last);
            space.integrity().leaving(Ref.vessel(id), () -> fleet.remove(id));
        }
    }

    /** L'équipage d'un véhicule retiré descend, et son corps s'en va. */
    private void leaveWorld(Vessel before, FleetVessel last) {
        UUID id = last.id();
        List.copyOf(last.crew()).forEach(member -> forceLeave(get(id).orElse(before), member.entity(),
                Convert.entity(space.server(), member.entity())));
        Embodiment link = fleet.get(id).orElse(last).embodiment();
        if (link != null && link.wrecked()) {
            // L'engin d'une épave est à lui-même : il reste, avec tout ce qu'il porte.
            letGo(id, link, bodies.get(id));
        } else if (shared(id, link)) {
            // Un mod a donné ce corps à un autre véhicule : il est à lui, et reste.
            forget(id);
        } else {
            // Le seul endroit qui retire un corps qui dure ; pas chargé, il le sera à son retour.
            discard(id);
            if (link != null) {
                provider(link.provider()).ifPresent(provider -> ModCalls.tell("body provider " + provider.id(),
                        () -> provider.removed(before)));
            }
            forget(id);
        }
        unannounced.remove(id);
        travelPlaces.remove(id);
        makers.remove(id);
        repaired.remove(id);
        initiated.remove(id);
    }

    /** Vrai si un autre véhicule a le corps de celui-ci : la même clé, ou le même objet sous les habillages des mods. */
    private boolean shared(UUID id, @Nullable Embodiment link) {
        UUID key = link == null ? null : link.key();
        VesselBody body = bare(bodies.get(id));
        return fleet.all().stream().filter(other -> !other.id().equals(id)).anyMatch(other -> key != null
                && other.embodiment() != null && key.equals(other.embodiment().key())
                || body != null && body == bare(bodies.get(other.id())));
    }

    private static @Nullable VesselBody bare(@Nullable VesselBody body) {
        VesselBody under = body;
        while (under instanceof ForwardingPilotableBody dressed) {
            under = dressed.delegate();
        }
        return under;
    }

    // Droits

    @Override
    public boolean mayCommand(ServerPlayer player, UUID id) {
        onServerThread();
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return false;
        }
        VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
        if (operatorBypass(player, vessel, type)) {
            return true;
        }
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
        if (operatorBypass(player, require(id), types.vesselTypes.get(require(id).type()).orElse(null))) {
            return true;
        }
        DestinationType type = types.destinationTypes.get(to.type()).orElse(null);
        if (type == null || !ModCalls.allows("access rule of " + to.type(),
                () -> type.allowed(player, view(require(id)), to.key()))) {
            return false;
        }
        // Puis la règle du véhicule et celle de n'importe quel mod, qui valent aussi pour les lieux du moteur.
        Vessel vessel = view(require(id));
        VesselType kind = types.vesselTypes.get(vessel.type()).orElse(null);
        return kind != null && ModCalls.allows("travel rule of " + vessel.type(),
                () -> kind.mayTravel(player, vessel, to))
                && ModCalls.accepted(new TravelPermissionEvent(player, vessel, to));
    }

    @Override
    public boolean mayBoard(ServerPlayer player, UUID id, Id role) {
        onServerThread();
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return false;
        }
        VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
        if (operatorBypass(player, vessel, type)) {
            return true;
        }
        return type != null && ModCalls.allows("boarding rule of " + vessel.type(),
                () -> type.mayBoard(player, view(vessel), role));
    }

    /** Vrai si cet opérateur passe outre les règles de ce véhicule ; un type absent ne l'empêche pas. */
    private boolean operatorBypass(ServerPlayer player, FleetVessel vessel, @Nullable VesselType type) {
        return space.operatorBypass(player) && (type == null || ModCalls.allows("operator rule of " + vessel.type(),
                () -> type.operatorsBypass(player, view(vessel))));
    }

    // Sièges

    /** Vrai tant que le moteur agit : voir {@link #acting}. */
    void acting(Runnable gesture) {
        boolean before = acting;
        acting = true;
        try {
            gesture.run();
        } finally {
            acting = before;
        }
    }

    /** Les véhicules qui ont un corps. */
    List<UUID> bodied() {
        return List.copyOf(bodies.keySet());
    }

    Optional<PilotableBody> pilotable(UUID id) {
        return bodies.get(id) instanceof PilotableBody body && valid(body) ? Optional.of(body) : Optional.empty();
    }

    /** Assoit qui attend de l'être ; sans corps ou sans sièges encore, plus tard. */
    private void seat(UUID entity) {
        UUID id = toSeat.get(entity);
        PilotableBody body = pilotable(id).orElse(null);
        if (body == null) {
            return;
        }
        ModCalls.tell("seats of vessel " + id, () -> {
            List<BodySeat> seats = body.seats();
            Entity present = Convert.entity(space.server(), entity);
            FleetVessel vessel = fleet.get(id).orElse(null);
            CrewMember member = vessel == null ? null : member(vessel, entity).orElse(null);
            if (seats.isEmpty() || present == null || member == null) {
                return;
            }
            // Un seul essai une fois les sièges connus : on ne rassoit pas sans fin qui s'est relevé. Un siège voulu
            // après un passage est retenté le temps dit : l'engin recopié peut ne pas le prendre tout de suite.
            toSeat.remove(entity);
            Wish wish = wishes.remove(entity);
            String wanted = wish == null ? null : wish.seat();
            BodySeat current = seatOf(body, entity).orElse(null);
            if (current != null && role(vessel, current).equals(member.role())
                    && (wanted == null || current.name().equals(wanted))) {
                return;
            }
            List<BodySeat> free = seats.stream().filter(seat -> body.occupant(seat.name()).isEmpty()).toList();
            // Le siège voulu ; sinon un qui donne ce poste ; à défaut, n'importe lequel qui n'est pas de conduite.
            BodySeat target = free.stream().filter(seat -> seat.name().equals(wanted)).findFirst()
                    .or(() -> free.stream().filter(seat -> role(vessel, seat).equals(member.role())).findFirst())
                    .orElse(current != null && !current.driver() ? current
                            : free.stream().filter(seat -> !seat.driver()).findFirst().orElse(null));
            if (target != null) {
                if (!target.equals(current)) {
                    acting(() -> {
                        if (!body.sit(target.name(), present) && wish != null
                                && space.server().getTickCount() < wish.until()) {
                            wishes.put(entity, wish);
                            toSeat.put(entity, id);
                        }
                    });
                }
            } else if (current != null) {
                // Plus aux commandes, et nulle part ailleurs où s'asseoir.
                acting(() -> body.unseat(present));
                unseated(entity, present);
            }
        });
    }

    private static Optional<BodySeat> seatOf(PilotableBody body, UUID entity) {
        return body.seats().stream().filter(seat -> body.occupant(seat.name()).filter(entity::equals).isPresent())
                .findFirst();
    }

    private void unseat(UUID id, UUID member, @Nullable Entity entity) {
        toSeat.remove(member, id);
        if (entity != null) {
            pilotable(id).ifPresent(body -> ModCalls.tell("seats of vessel " + id,
                    () -> acting(() -> body.unseat(entity))));
        }
        unseated(member, entity);
    }

    /** N'est plus à un siège : rien à attendre à son retour. */
    private void unseated(UUID entity, @Nullable Entity present) {
        seated.remove(entity);
        reseating.remove(entity);
        if (present instanceof ServerPlayer player) {
            player.getPersistentData().remove(SEAT_TAG);
        }
    }

    private Id role(FleetVessel vessel, BodySeat seat) {
        Id usual = seat.driver() ? CrewMember.PILOT : CrewMember.PASSENGER;
        VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
        return type == null ? usual
                : ModCalls.ask("seat role of " + vessel.type(), usual, () -> type.role(view(vessel), seat));
    }

    /**
     * Le poste d'un assis : celui du siège, sauf s'il en a un qu'aucun siège ne donne, propre à un mod, qui est gardé.
     */
    private Id roleAt(FleetVessel vessel, @Nullable CrewMember member, BodySeat seat) {
        if (member == null || member.role().equals(CrewMember.PILOT) || member.role().equals(CrewMember.PASSENGER)) {
            return role(vessel, seat);
        }
        boolean ofASeat = pilotable(vessel.id()).map(body -> ModCalls.ask("seats of vessel " + vessel.id(), false,
                () -> body.seats().stream().anyMatch(other -> role(vessel, other).equals(member.role()))))
                .orElse(false);
        return ofASeat ? role(vessel, seat) : member.role();
    }

    /** Vrai si cette entité peut occuper ce siège. */
    private boolean permitted(FleetVessel vessel, Entity passenger, BodySeat seat) {
        CrewMember member = member(vessel, passenger.getUUID()).orElse(null);
        Id wanted = role(vessel, seat);
        if (member != null && (member.role().equals(wanted)
                || !seat.driver() && wanted.equals(CrewMember.PASSENGER))) {
            return true;
        }
        if (passenger instanceof ServerPlayer player) {
            return mayBoard(player, vessel.id(), wanted);
        }
        return member == null || !seat.driver();
    }

    /** Retient où chacun est assis, avec son poste, et le dit aux mods. */
    private void record(FleetVessel vessel, Entity passenger, BodySeat seat) {
        UUID entity = passenger.getUUID();
        CrewMember member = member(vessel, entity).orElse(null);
        if (member == null) {
            return;
        }
        Seated before = seated.put(entity, new Seated(vessel.id(), seat));
        if (passenger instanceof ServerPlayer player) {
            player.getPersistentData().putUUID(SEAT_TAG, vessel.id());
        }
        if (before == null || !before.vessel().equals(vessel.id()) || !before.seat().name().equals(seat.name())) {
            ModCalls.accepted(new VesselSeatEvent.Entered(view(require(vessel.id())), passenger, seat, member.role(),
                    before != null && before.vessel().equals(vessel.id()) ? before.seat() : null));
        }
    }

    /** Juge ceux qui ont pris place sans l'avoir été, dès que le corps a ses sièges. */
    private void reviewSeats() {
        for (UUID id : List.copyOf(unjudged)) {
            PilotableBody body = pilotable(id).orElse(null);
            if (fleet.get(id).isEmpty()) {
                unjudged.remove(id);
            } else if (body != null && ModCalls.allows("vessel body", body::ready)) {
                unjudged.remove(id);
                ModCalls.tell("seats of vessel " + id, () -> watch(id, body));
            }
        }
    }

    private void watch(UUID id, PilotableBody body) {
        for (BodySeat seat : body.seats()) {
            UUID entity = body.occupant(seat.name()).orElse(null);
            FleetVessel vessel = fleet.get(id).orElse(null);
            if (entity == null || vessel == null) {
                continue;
            }
            if (member(vessel, entity).isEmpty()) {
                // Assis dans l'engin libre d'une épave avant que son véhicule ne le reprenne.
                Entity present = Convert.entity(space.server(), entity);
                if (present != null && (refusal(vessel, seat, present) != null || !seat(id, seat, present))) {
                    acting(() -> body.unseat(present));
                }
                continue;
            }
            Seated known = seated.get(entity);
            if (known != null && known.vessel().equals(id) && known.seat().name().equals(seat.name())) {
                continue;
            }
            Entity present = Convert.entity(space.server(), entity);
            if (present != null) {
                moved(vessel, body, present, known != null && known.vessel().equals(id) ? known.seat() : null, seat);
            }
        }
    }

    /** Une place prise sans avoir été jugée : on la juge, et on la défait si elle est refusée. */
    private void moved(FleetVessel vessel, PilotableBody body, Entity passenger, @Nullable BodySeat from, BodySeat to) {
        UUID entity = passenger.getUUID();
        CrewMember member = member(vessel, entity).orElseThrow();
        // Rassis de mémoire : son poste reste. Changé de siège : il suit le siège.
        Id role = from == null ? member.role() : roleAt(vessel, member, to);
        if (!permitted(vessel, passenger, to)
                || from != null && !ModCalls.accepted(
                        new VesselSeatEvent.Enter(view(vessel), passenger, to, role, from))
                || !role.equals(member.role())
                        && !ModCalls.accepted(new VesselBoardEvent(view(vessel), passenger, role))) {
            back(vessel, body, passenger, from);
            return;
        }
        fleet.board(vessel.id(), entity, role, Integer.MAX_VALUE);
        record(require(vessel.id()), passenger, to);
    }

    /** Le remet là d'où il vient, sinon à un siège permis, sinon le relève ; il reste de l'équipage. */
    private void back(FleetVessel vessel, PilotableBody body, Entity passenger, @Nullable BodySeat from) {
        List<BodySeat> free = body.seats().stream().filter(seat -> body.occupant(seat.name()).isEmpty())
                .filter(seat -> permitted(vessel, passenger, seat)).toList();
        BodySeat target = free.stream().filter(seat -> from != null && seat.name().equals(from.name())).findFirst()
                .orElse(free.stream().findFirst().orElse(null));
        if (target != null) {
            seated.put(passenger.getUUID(), new Seated(vessel.id(), target));
            acting(() -> body.sit(target.name(), passenger));
        } else {
            acting(() -> body.unseat(passenger));
            unseated(passenger.getUUID(), passenger);
        }
    }

    /** Le joueur quitte le serveur : sa place reste la sienne. */
    void departing(UUID player) {
        departing.add(player);
        reseating.remove(player);
    }

    /** Le joueur revient : s'il était assis, on attend qu'il le soit de nouveau. */
    void returning(ServerPlayer player) {
        UUID id = player.getUUID();
        departing.remove(id);
        Seated was = seated.remove(id);
        int wait = SpaceConfig.RESEAT_SECONDS.get() * 20;
        CompoundTag kept = player.getPersistentData();
        if (wait > 0 && kept.hasUUID(SEAT_TAG)
                && fleet.vesselOf(id).filter(vessel -> vessel.id().equals(kept.getUUID(SEAT_TAG))).isPresent()) {
            reseating.put(id, space.server().getTickCount() + wait);
            left.put(id, was == null ? "" : was.seat().name());
        }
    }

    /** Un joueur revenu qui n'a pas retrouvé son siège n'est pas gardé à bord : aucun autre véhicule ne le prendrait. */
    private void releaseUnseated() {
        int now = space.server().getTickCount();
        for (UUID id : List.copyOf(reseating.keySet())) {
            if (reseating.get(id) > now) {
                continue;
            }
            reseating.remove(id);
            ServerPlayer player = space.server().getPlayerList().getPlayer(id);
            FleetVessel vessel = fleet.vesselOf(id).orElse(null);
            if (player == null || vessel == null || player.isPassenger()
                    && pilotable(vessel.id()).map(body -> ModCalls.ask("seats of vessel " + vessel.id(), false,
                            () -> seatOf(body, id).isPresent())).orElse(false)) {
                continue;
            }
            player.getPersistentData().remove(SEAT_TAG);
            if (ModCalls.accepted(new VesselLeaveEvent(view(vessel), id, player, false))
                    && fleet.get(vessel.id()).isPresent()) {
                fleet.leave(vessel.id(), id);
                unseat(vessel.id(), id, player);
            }
        }
    }

    /** À chaque tick. */
    void tickSeats() {
        bringBack();
        announce();
        reviewSeats();
        releaseUnseated();
    }

    private Collection<Entity> riders(PilotableBody body) {
        List<Entity> riders = new ArrayList<>(body.carried());
        body.seats().forEach(seat -> body.occupant(seat.name())
                .map(entity -> Convert.entity(space.server(), entity)).ifPresent(riders::add));
        return riders;
    }

    private void carriedAway(Collection<? extends Entity> entities) {
        entities.forEach(entity -> {
            if (entity instanceof ServerPlayer player) {
                space.regions().forget(player.getUUID());
            }
        });
    }

    /** {@return pourquoi cette entité ne peut pas prendre ce siège, {@code null} si elle le peut} Les mods sont interrogés. */
    @Nullable
    private String refusal(FleetVessel vessel, BodySeat seat, Entity passenger) {
        UUID entity = passenger.getUUID();
        if (fleet.vesselOf(entity).filter(other -> !other.id().equals(vessel.id())).isPresent()) {
            return "eriniumspace.seat.aboard_elsewhere";
        }
        CrewMember member = member(vessel, entity).orElse(null);
        if (member == null && vessel.crew().size() >= capacity(vessel)) {
            return "eriniumspace.seat.full";
        }
        Id role = roleAt(vessel, member, seat);
        if (!permitted(vessel, passenger, seat)) {
            return "eriniumspace.seat.not_allowed";
        }
        Seated known = seated.get(entity);
        if ((member == null || !member.role().equals(role))
                && !ModCalls.accepted(new VesselBoardEvent(view(vessel), passenger, role))
                || !ModCalls.accepted(new VesselSeatEvent.Enter(view(vessel), passenger, seat, role,
                        known != null && known.vessel().equals(vessel.id()) ? known.seat() : null))) {
            return "eriniumspace.seat.cancelled";
        }
        return null;
    }

    /** Qui a pris un siège permis est de l'équipage, à son poste. Faux s'il n'y a plus de quoi l'en mettre. */
    private boolean seat(UUID id, BodySeat seat, Entity passenger) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        UUID entity = passenger.getUUID();
        if (vessel == null || !fleet.board(id, entity, roleAt(vessel, member(vessel, entity).orElse(null), seat),
                Integer.MAX_VALUE)) {
            return false;
        }
        record(require(id), passenger, seat);
        return true;
    }

    /** Ce que le moteur dit des sièges des engins qui sont des corps de véhicules. */
    private final class Seats implements SeatRules {
        /** L'engin d'une épave n'est à personne : qui s'y assoit n'est pas jugé. */
        private Optional<FleetVessel> of(UUID body) {
            return linked(body).filter(vessel -> !vessel.embodiment().wrecked());
        }

        @Override
        public String mayEnter(UUID body, BodySeat seat, Entity passenger) {
            FleetVessel vessel = of(body).orElse(null);
            if (vessel == null || acting) {
                return null;
            }
            String refusal = refusal(vessel, seat, passenger);
            if (refusal == null) {
                admitted.add(passenger.getUUID());
            }
            return refusal;
        }

        @Override
        public boolean entered(UUID body, BodySeat seat, Entity passenger) {
            FleetVessel vessel = of(body).orElse(null);
            UUID entity = passenger.getUUID();
            boolean judged = admitted.remove(entity);
            if (vessel == null) {
                return true;
            }
            if (acting) {
                record(vessel, passenger, seat);
                return true;
            }
            CrewMember member = member(vessel, entity).orElse(null);
            // Sans jugement, AxionEngine le rassoit de mémoire : seulement qui est toujours de l'équipage.
            if (!judged && member == null) {
                return false;
            }
            toSeat.remove(entity);
            if (!judged) {
                // Jugé au tick suivant, quand le corps est là avec ses sièges ; son poste ne change pas.
                seated.remove(entity);
                unjudged.add(vessel.id());
                return true;
            }
            return seat(vessel.id(), seat, passenger);
        }

        @Override
        public String mayExit(UUID body, BodySeat seat, Entity passenger) {
            FleetVessel vessel = of(body).orElse(null);
            if (vessel == null || acting || !(passenger instanceof ServerPlayer player)) {
                return null;
            }
            boolean inFlight = vessel.state() instanceof VesselState.Flying
                    || vessel.state() instanceof VesselState.Travelling;
            VesselType type = types.vesselTypes.get(vessel.type()).orElse(null);
            // Une règle qui lève ne doit enfermer personne : celle par défaut vaut alors.
            boolean may = type == null ? !inFlight : ModCalls.ask("seat rule of " + vessel.type(), !inFlight,
                    () -> type.mayLeaveSeat(player, view(vessel), seat, inFlight));
            if (!may) {
                return "eriniumspace.seat.in_flight";
            }
            CrewMember member = member(vessel, passenger.getUUID()).orElse(null);
            // AxionEngine demande avant de chercher une place : la descente peut ne pas avoir lieu.
            return member == null
                    || ModCalls.accepted(new VesselSeatEvent.Leave(view(vessel), passenger, seat, member.role()))
                            ? null : "eriniumspace.seat.cancelled";
        }

        @Override
        public void exited(UUID body, BodySeat seat, Entity passenger) {
            UUID entity = passenger.getUUID();
            FleetVessel vessel = of(body).orElse(null);
            // Ne descend pas : qui part du serveur, qui est déplacé par le moteur, qui est déchargé.
            if (vessel == null || acting || departing.contains(entity)
                    || passenger instanceof ServerPlayer player && player.hasDisconnected()
                    || passenger.getRemovalReason() != null && !passenger.getRemovalReason().shouldDestroy()
                    || member(vessel, entity).isEmpty()) {
                return;
            }
            forceLeave(vessel.id(), entity, passenger);
        }

        @Override
        public void carriedAway(Collection<? extends Entity> entities) {
            VesselServiceImpl.this.carriedAway(entities);
        }
    }

    // Corps

    private static boolean valid(VesselBody body) {
        return ModCalls.allows("vessel body", body::valid);
    }

    /** Vrai si le corps de ce véhicule, qui ne dure pas, vient d'un fournisseur qui l'emmène en trajet. */
    boolean carriedOnTrips(UUID id) {
        return image(id) && provider(makers.get(id).provider()).map(VesselServiceImpl::travels).orElse(false);
    }

    private static boolean travels(VesselBodyProvider provider) {
        return ModCalls.allows("body provider " + provider.id(), provider::travelsWithCrew);
    }

    /** Retient la place, dans la zone de vol, où attend pendant son trajet le corps de ce véhicule, s'il est en route. */
    void travelPlace(UUID id, WorldPos at) {
        if (fleet.get(id).map(FleetVessel::state).orElse(null) instanceof VesselState.Travelling leg) {
            travelPlaces.put(id, new TravelPlace(leg, at));
        }
    }

    /** La place d'un véhicule en route ; après un redémarrage, une case libre de la zone de son départ. */
    private WorldPos travelPlace(UUID id, VesselState.Travelling leg) {
        TravelPlace known = travelPlaces.get(id);
        if (known != null && known.leg() == leg) {
            return known.at();
        }
        if (providers().stream().noneMatch(VesselServiceImpl::travels)) {
            return null;
        }
        return space.flights().zoneOf(leg.start().position().system()).map(zone -> {
            WorldPos at = freePlace(zone, leg.start().orientation());
            travelPlaces.put(id, new TravelPlace(leg, at));
            return at;
        }).orElse(null);
    }

    /** {@return où attendent, dans cette zone de vol, les corps des véhicules en route} Un trajet fini n'en tient plus. */
    List<Vec3d> travelPlaces(Id dimension) {
        return travelPlaces.entrySet().stream()
                .filter(entry -> fleet.get(entry.getKey()).map(FleetVessel::state).orElse(null) == entry.getValue().leg())
                .map(entry -> entry.getValue().at()).filter(at -> at.dimension().equals(dimension)).map(WorldPos::position)
                .toList();
    }

    /** {@return où sont, dans ce monde, les corps que plus aucun véhicule n'a, d'après ce qu'on en sait} */
    List<Vec3d> strays(Id dimension) {
        return Stream.concat(fleet.strays().values().stream(), fleet.copies().values().stream()
                .flatMap(copies -> copies.values().stream())).map(Stray::at).filter(at -> at.dimension().equals(dimension))
                .map(WorldPos::position).toList();
    }

    /** Ce monde est retiré : les engins que plus aucun véhicule n'avait y étaient, et s'en vont avec lui. */
    void worldRemoved(Id dimension) {
        fleet.forgetWorld(dimension);
    }

    /** Vrai si ce véhicule tient à un corps qu'on ne retire pas pour le refaire ailleurs. */
    boolean keepsBody(UUID id) {
        return fleet.get(id).flatMap(FleetVessel::bodyLink).map(link -> !link.wrecked()).orElse(false);
    }

    /** Retire le corps d'un véhicule qui quitte le monde, sauf s'il dure : lui reste, et celui d'une épave aussi. */
    private void release(UUID id) {
        if (image(id) || fleet.get(id).flatMap(FleetVessel::bodyLink).isEmpty()) {
            discard(id);
        }
    }

    private void discard(UUID id) {
        makers.remove(id);
        VesselBody body = dropBody(id);
        if (body != null) {
            ModCalls.tell("release of the body of vessel " + id, body::release);
        }
    }

    private Optional<Id> definition(Vessel vessel) {
        return types.vesselTypes.get(vessel.type()).flatMap(type -> ModCalls.ask("definition of " + vessel.type(),
                Optional.empty(), () -> type.definition(vessel)));
    }

    private Pose poseWithoutBody(UUID id) {
        return fleet.get(id)
                .flatMap(vessel -> stated(vessel, context(now())))
                .orElse(null);
    }

    /**
     * Par rang, le plus haut d'abord ; au même rang ceux des mods, puis celui du moteur s'il a de quoi travailler (rang
     * 0). Demandé pour chaque corps qu'on cherche, rangé une fois par tick au plus.
     */
    private List<VesselBodyProvider> providers() {
        int now = space.server().getTickCount();
        if (now != rankedAt) {
            List<Ranked<VesselBodyProvider>> all = new ArrayList<>();
            types.bodyProviders.all().forEach(provider -> all.add(new Ranked<>(ModCalls.ask(
                    "priority of body provider " + provider.id(), 0, provider::priority), provider.id(), provider)));
            engine.filter(provider -> AxionBridge.ready())
                    .ifPresent(provider -> all.add(new Ranked<>(provider.priority(), provider.id(), provider)));
            all.sort(Comparator.comparingInt((Ranked<VesselBodyProvider> provider) -> provider.priority()).reversed());
            ranked = all.stream().map(Ranked::rule).toList();
            rankedAt = now;
        }
        return ranked;
    }

    private Optional<VesselBodyProvider> provider(Id id) {
        for (VesselBodyProvider provider : providers()) {
            if (provider.id().equals(id)) {
                return Optional.of(provider);
            }
        }
        return Optional.empty();
    }

    /**
     * Vrai si le monde de ce corps, ou ce qui l'a fait, n'est pas là et que rien ne dit qu'il reviendra. Un monde que le moteur
     * a créé et fermé se rouvrira, et son propre fournisseur attend AxionEngine ; les mods, eux, déclarent le leur avant que le
     * serveur ne commence. Un autre monde peut encore s'ouvrir : on lui laisse le temps qu'on laisse à un corps introuvable.
     */
    private boolean absent(Embodiment link) {
        if (!link.provider().equals(AxionBridge.BODIES) && types.bodyProviders.get(link.provider()).isEmpty()) {
            return true;
        }
        Id world = link.at().dimension();
        return Convert.level(space.server(), world) == null && space.dimensionRecords().get(world)
                .filter(record -> record.origin() == Origin.CREATED && record.phase() != Phase.REMOVED).isEmpty();
    }

    private static boolean persistent(VesselBodyProvider provider) {
        return ModCalls.allows("body provider " + provider.id(), provider::persistent);
    }

    private static BlockPos block(WorldPos at) {
        return BlockPos.containing(at.position().x(), at.position().y(), at.position().z());
    }

    private static boolean entitiesLoaded(ServerLevel level, WorldPos at) {
        return level.areEntitiesLoaded(ChunkPos.asLong(block(at)));
    }

    /** Le corps noté d'un véhicule, ou un corps pour un véhicule posé qui n'en a pas et dont le chunk est actif. */
    private void embody(UUID id) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null || bodies.containsKey(id)) {
            return;
        }
        if (vessel.embodiment() != null) {
            if (!vessel.embodiment().wrecked()) {
                find(vessel, vessel.embodiment(), lost.contains(id));
            }
            return;
        }
        boolean travelling = vessel.state() instanceof VesselState.Travelling;
        boolean flying = travelling || vessel.state() instanceof VesselState.Flying;
        WorldPos at = vessel.state() instanceof VesselState.Landed landed ? landed.at()
                : vessel.state() instanceof VesselState.Flying flight ? flight.at()
                : vessel.state() instanceof VesselState.Travelling leg ? travelPlace(id, leg) : null;
        if (at == null) {
            return;
        }
        ServerLevel level = Convert.level(space.server(), at.dimension());
        if (level == null || !level.isPositionEntityTicking(block(at))) {
            return;
        }
        for (VesselBodyProvider provider : providers()) {
            // En route, seul qui emmène son équipage est redemandé.
            if (travelling && !travels(provider)) {
                continue;
            }
            boolean lasting = persistent(provider);
            // Ses entités se chargent après le chunk : un engin non noté, après un arrêt brutal, y est peut-être.
            if (lasting && !entitiesLoaded(level, at)) {
                return;
            }
            VesselBody body = ModCalls.ask("body provider " + provider.id(), Optional.<VesselBody>empty(),
                    () -> flying ? provider.embodyInFlight(view(vessel), level, at).map(VesselBody.class::cast)
                            : provider.embody(view(vessel), level, at)).orElse(null);
            if (body != null) {
                take(id, body, BodyCause.CREATED);
                UUID key = ModCalls.ask("body of vessel " + id, Optional.<UUID>empty(), body::key).orElse(null);
                makers.put(id, new Maker(provider.id(), false, key));
                if (travelling && bodies.get(id) instanceof PilotableBody held) {
                    SpaceServer.guard("holding vessel " + id, () -> held.hold(Passages.HELD));
                }
                if (lasting) {
                    SpaceServer.guard("body of vessel " + id, () -> {
                        link(provider.id(), id, body);
                        makers.put(id, new Maker(provider.id(), true, key));
                    });
                }
                return;
            }
        }
    }

    /** Ce corps passé aux décorateurs des mods ; ce qui échoue laisse le corps tel quel. */
    private PilotableBody decorated(UUID id, PilotableBody body) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        if (vessel == null) {
            return body;
        }
        PilotableBody dressed = body;
        for (PilotableBodyDecorator decorator : types.bodyDecorators.all()) {
            PilotableBody inner = dressed;
            PilotableBody outer = ModCalls.ask("pilotable body decorator", inner,
                    () -> decorator.decorate(view(vessel), inner));
            dressed = outer == null ? inner : outer;
        }
        return dressed;
    }

    /** Ce corps est désormais celui du véhicule ; il sera annoncé aux mods dès qu'il sera prêt. */
    private void take(UUID id, VesselBody found, BodyCause cause) {
        VesselBody body = found instanceof PilotableBody pilotable ? decorated(id, pilotable) : found;
        setBody(id, body);
        missing.remove(id);
        lost.remove(id);
        Embodiment link = fleet.get(id).map(FleetVessel::embodiment).orElse(null);
        if (link != null) {
            loose.remove(link.handle(id));
        }
        if (cause == BodyCause.LOADED) {
            makers.remove(id);
            if (link != null && link.claimed()) {
                reclaimed(id, body);
            }
            steady(id, body);
        }
        BodyCause news = repaired.remove(id) ? BodyCause.REPLACED : cause;
        // Un corps neuf perdu avant d'avoir été annoncé reste à annoncer comme neuf : un mod l'initialise là.
        if (news == BodyCause.LOADED) {
            unannounced.putIfAbsent(id, news);
        } else {
            unannounced.put(id, news);
        }
    }

    /**
     * Un engin retrouvé garde ce qui le retenait quand il a été déchargé : il n'a plus à l'être si son véhicule est posé ou en
     * vol, et doit l'être sinon. En passage, c'est le passage qui le dit.
     */
    private void steady(UUID id, VesselBody body) {
        VesselState state = fleet.get(id).map(FleetVessel::state).orElse(null);
        if (!(body instanceof PilotableBody craft)) {
            return;
        }
        // Retenu dans le doute : c'est bien le sien.
        assured(craft);
        if (space.passages().passing(id) || fleet.passage(id).isPresent()) {
            return;
        }
        boolean flying = state instanceof VesselState.Flying;
        ModCalls.tell("the body of vessel " + id, () -> {
            if (flying || state instanceof VesselState.Landed) {
                craft.unhold(Passages.HELD);
            } else {
                craft.hold(Passages.HELD);
            }
            if (!flying) {
                craft.unhold(Flights.UNMANNED);
            }
        });
    }

    private void announce() {
        for (UUID id : List.copyOf(unannounced.keySet())) {
            VesselBody body = bodies.get(id);
            FleetVessel vessel = fleet.get(id).orElse(null);
            if (body == null || vessel == null || !valid(body) || !ModCalls.allows("vessel body", body::ready)) {
                continue;
            }
            BodyCause cause = unannounced.remove(id);
            Vessel view = view(vessel);
            ModCalls.accepted(new VesselBodyAttachedEvent(view, body, cause));
            types.vesselTypes.get(vessel.type()).ifPresent(type -> ModCalls.tell("body rule of " + type.id(),
                    () -> type.bodyAttached(space.server(), view, body, cause)));
        }
    }

    /** Vrai si cette entité est le corps d'un véhicule ou l'une de ses pièces. */
    boolean isBody(Entity entity) {
        return bodies.values().stream()
                .anyMatch(body -> valid(body) && ModCalls.allows("vessel body", () -> body.holds(entity)));
    }

    private void link(Id provider, UUID id, VesselBody body) {
        UUID key = body.key().orElse(null);
        WorldPos at = body.location();
        if (key != null) {
            // L'engin qu'une épave avait laissé est à celui qui le prend, par quelque fournisseur que ce soit : elle n'a plus
            // rien à reprendre, et réparée elle en aura un neuf.
            for (FleetVessel other : fleet.all()) {
                Embodiment had = other.embodiment();
                if (other.id().equals(id) || had == null || !key.equals(had.key())) {
                    continue;
                }
                if (had.leftBehind()) {
                    wrecked(other, true);
                } else if (had.claimed()) {
                    bodiless(other);
                }
            }
            loose.remove(key);
        }
        fleet.update(require(id).withBody(new Embodiment(provider, key, at, false)));
        // Donné par un mod, c'est peut-être un engin qu'on tenait, sous un habillage à lui. Pas chargé, il l'est à son retour.
        assured(body);
        if (key != null) {
            craft(key, at.dimension()).ifPresent(VesselServiceImpl::assured);
        }
    }

    /** @param copies vrai pour prendre aussi, faute de mieux, un second exemplaire noté dans un autre monde */
    private void find(FleetVessel vessel, Embodiment link, boolean copies) {
        found(vessel, link).filter(body -> copies || link.key() == null || !copied(link.key(), body))
                .ifPresent(body -> take(vessel.id(), body, BodyCause.LOADED));
    }

    private boolean copied(UUID key, VesselBody body) {
        WorldPos at = ModCalls.ask("body location", null, body::location);
        return at != null && fleet.copy(key, at.dimension()).isPresent();
    }

    /** {@return le corps qui dure de ce véhicule, s'il est chargé} */
    private Optional<VesselBody> found(FleetVessel vessel, Embodiment link) {
        VesselBodyProvider provider = provider(link.provider()).orElse(null);
        ServerLevel level = Convert.level(space.server(), link.at().dimension());
        return provider == null || level == null ? Optional.empty() : ModCalls.ask("body provider " + provider.id(),
                Optional.<VesselBody>empty(), () -> provider.find(view(vessel), level));
    }

    /**
     * L'engin d'une épave est à lui-même : on retient seulement où il est, pour que la réparation le reprenne là. Déchargé
     * pendant que le moteur le tenait, il est lâché dès qu'il reparaît. Ceux du moteur se signalent alors
     * ({@link Crafts#appeared}) ; le corps d'un mod, rien ne le dit : il faut le chercher.
     */
    private void trace(FleetVessel wreck, Embodiment link) {
        UUID id = wreck.id();
        UUID handle = link.handle(id);
        boolean engine = link.provider().equals(AxionBridge.BODIES);
        if (!gathered || !engine) {
            // AxionEngine rend l'engin de cette clé dans quelque monde qu'il soit. Ailleurs que là où il a été laissé, c'est
            // peut-être un second exemplaire : il est jugé quand il se montre, et ne change rien à la place qu'on connaît.
            VesselBody craft = found(wreck, link).filter(VesselServiceImpl::valid)
                    .filter(body -> !engine || in(body, link.at().dimension())).orElse(null);
            // Son fournisseur a pu le rendre, le réparer ou le donner pendant qu'on le lui demandait.
            if (fleet.get(id).map(FleetVessel::embodiment).filter(now -> now.leftBehind() && now.handle(id).equals(handle))
                    .isEmpty()) {
                return;
            }
            if (craft == null) {
                loose.remove(handle);
            } else if (loose.put(handle, craft) == null) {
                free(craft);
            }
        }
        VesselBody craft = loose.get(handle);
        if (craft != null) {
            follow(id, craft.location());
        }
    }

    /**
     * Un corps noté qu'on ne retrouve pas n'est dit introuvable que si sa place est chargée depuis un moment, que son
     * fournisseur est là, et que tout l'équipage est là aussi : un joueur parti peut avoir emporté son engin avec lui.
     * Introuvable n'est pas détruit : on continue de le chercher. Celui qu'un véhicule réparé attend est alors remplacé, et de
     * même quand c'est son monde ou son fournisseur qui n'est plus là.
     */
    private void look(FleetVessel wanting, Embodiment wanted) {
        UUID id = wanting.id();
        find(wanting, wanted, lost.contains(id));
        FleetVessel vessel = fleet.get(id).orElse(null);
        Embodiment link = vessel == null ? null : vessel.embodiment();
        int patience = SpaceConfig.BODY_SEARCH_TICKS.get();
        if (link == null || link.wrecked() || bodies.containsKey(id) || lost.contains(id) || patience == 0
                || !(link.claimed() && absent(link)) && !sought(vessel, link)) {
            missing.remove(id);
            return;
        }
        int now = space.server().getTickCount();
        if (now - missing.computeIfAbsent(id, unused -> now) < patience) {
            return;
        }
        missing.remove(id);
        // Il n'est pas là où on le savait : un second exemplaire noté ailleurs, s'il est chargé, est le seul, donc le bon.
        find(vessel, link, true);
        FleetVessel still = fleet.get(id).filter(read -> link.equals(read.embodiment())).orElse(null);
        if (still == null || bodies.containsKey(id)) {
            return;
        }
        if (link.claimed()) {
            space.simulation().store().batch(false, () -> startAnew(still, link));
            embody(id);
            EriniumSpace.LOGGER.info(bodies.containsKey(id)
                    ? "The craft vessel {} was waiting for is no longer there: it has a new one"
                    : "The craft vessel {} was waiting for is no longer there: it gets a new one once it is where a body can be made",
                    id);
            return;
        }
        lost.add(id);
        Vessel view = view(require(id));
        EriniumSpace.LOGGER.warn("The body of vessel {} cannot be found: it is kept, and looked for", id);
        ModCalls.accepted(new VesselBodyMissingEvent(view));
        types.vesselTypes.get(vessel.type()).ifPresent(type -> ModCalls.tell("missing body rule of " + type.id(),
                () -> type.bodyMissing(space.server(), view)));
    }

    /** Vrai si l'on verrait le corps de ce véhicule, s'il était à la place qu'on lui connaît. */
    private boolean sought(FleetVessel vessel, Embodiment link) {
        ServerLevel level = Convert.level(space.server(), link.at().dimension());
        return level != null && provider(link.provider()).isPresent() && level.isPositionEntityTicking(block(link.at()))
                && entitiesLoaded(level, link.at()) && vessel.crew().stream()
                        .allMatch(member -> Convert.entity(space.server(), member.entity()) != null);
    }

    private boolean isWreck(UUID id) {
        return fleet.get(id).map(this::view).filter(Vessel::wrecked).isPresent();
    }

    /**
     * Ce véhicule est une épave pour de bon : il lâche son corps et son équipage, et les mods l'apprennent. L'un d'eux peut
     * le réparer ou le retirer aussitôt : ce qui suit est alors celui d'un autre, et rien n'y est plus touché.
     */
    private void fallen(UUID id) {
        if (!isWreck(id)) {
            return;
        }
        FleetVessel vessel = require(id);
        repaired.remove(id);
        letGo(id, vessel.embodiment(), bodies.get(id));
        EriniumSpace.LOGGER.warn("Vessel {} is destroyed: it is a wreck now", id);
        ModCalls.accepted(new VesselBodyLostEvent(view(vessel)));
        if (!isWreck(id)) {
            return;
        }
        types.vesselTypes.get(vessel.type()).ifPresent(type -> ModCalls.tell("body loss rule of " + type.id(),
                () -> type.bodyLost(space.server(), view(vessel))));
        for (CrewMember member : fleet.get(id).map(FleetVessel::crew).map(List::copyOf).orElse(List.of())) {
            if (!isWreck(id)) {
                return;
            }
            forceLeave(id, member.entity(), Convert.entity(space.server(), member.entity()));
        }
    }

    /** Les corps disparus sont lâchés, les véhicules posés en reçoivent un, la place des corps est retenue. */
    void tickBodies() {
        // Un jugement qu'aucun siège n'a confirmé (un autre mod a refusé après nous) ne vaut plus.
        admitted.clear();
        AxionBridge.drain(new Crafts(), this::poseWithoutBody, (id, pose) -> space.flights().relocate(id, pose));
        toSeat.entrySet().removeIf(entry -> !fleet.vesselOf(entry.getKey())
                .filter(vessel -> vessel.id().equals(entry.getValue())).isPresent());
        List.copyOf(toSeat.keySet()).forEach(this::seat);
        for (UUID id : List.copyOf(bodies.keySet())) {
            VesselBody body = bodies.get(id);
            if (!valid(body)) {
                // Un fournisseur qui ne dit pas ses sorties (AxionEngine les dit depuis D4) : sa dernière place
                // d'abord, c'est là qu'il faudra le chercher.
                ModCalls.tell("body of vessel " + id, () -> follow(id, body.location()));
                dropBody(id);
            }
        }
        Map.copyOf(loose).forEach((handle, craft) -> {
            if (!valid(craft)) {
                loose.remove(handle, craft);
            }
        });
        boolean ready = AxionBridge.ready();
        for (FleetVessel listed : fleet.all()) {
            UUID id = listed.id();
            // Relu : un mod appelé pour un véhicule d'avant a pu réparer celui-ci, le changer ou le retirer.
            FleetVessel vessel = fleet.get(id).orElse(null);
            if (vessel == null) {
                continue;
            }
            Embodiment link = vessel.embodiment();
            if (link != null && link.wrecked()) {
                if (link.leftBehind() && !space.passages().passing(id)) {
                    SpaceServer.guard("craft of the wreck " + id, () -> trace(vessel, link));
                }
                continue;
            }
            VesselBody body = bodies.get(id);
            if (body == null) {
                if (link != null) {
                    SpaceServer.guard("body of vessel " + id, () -> look(vessel, link));
                } else if (!space.passages().passing(id)) {
                    embody(id);
                }
                continue;
            }
            missing.remove(id);
            ModCalls.tell("body of vessel " + id, () -> follow(id, body.location()));
        }
        fleet.strays().keySet().forEach(this::track);
        fleet.copies().forEach((key, copies) -> copies.forEach((world, copy) -> craft(key, world).ifPresent(craft -> ModCalls
                .tell("a second copy of a craft", () -> fleet.putCopy(key, copy.moved(craft.location()))))));
        gathered |= ready;
        watchLinks();
    }

    /** Retient où est ce corps que plus aucun véhicule n'a, s'il est chargé. */
    private void track(UUID stray) {
        if (!gathered && !loose.containsKey(stray)) {
            // Seulement dans le monde où on le sait : ailleurs, c'est peut-être un second exemplaire.
            fleet.stray(stray).flatMap(known -> craft(stray, known.at().dimension())).ifPresent(craft -> loose.put(stray, craft));
        }
        VesselBody craft = loose.get(stray);
        if (craft != null) {
            ModCalls.tell("a body nobody has", () -> place(stray, craft.location()));
        }
    }

    private void place(UUID stray, @Nullable WorldPos at) {
        if (at != null) {
            fleet.stray(stray).ifPresent(known -> fleet.putAside(stray, known.moved(at)));
        }
    }

    /**
     * Retient où est le corps : la place du véhicule posé, et celle de son lien. Une épave, elle, ne suit pas son engin. La
     * fiche se relit ici : demander sa place à un corps est appeler un mod.
     */
    private void follow(UUID id, @Nullable WorldPos at) {
        FleetVessel vessel = fleet.get(id).orElse(null);
        // En passage, c'est le passage qui dit où il est.
        if (vessel == null || at == null || space.passages().passing(id) || twin(id, at)) {
            return;
        }
        FleetVessel changed = vessel;
        Embodiment link = vessel.embodiment();
        if (link != null && link.wrecked() && !link.leftBehind()) {
            return;
        }
        if ((link == null || !link.wrecked())
                && (vessel.state() instanceof VesselState.Landed || vessel.state() instanceof VesselState.Flying)) {
            // Passé dans le monde d'une autre surface, ou sorti de la zone par ailleurs (commande, autre mod) : il y est posé.
            VesselState there = grounded(vessel.state(), at);
            if (there != vessel.state()) {
                changed = changed.withState(there);
            }
        }
        if (link != null && !at.equals(link.at())) {
            changed = changed.withBody(link.moved(at));
        }
        if (changed != vessel) {
            fleet.update(changed);
        }
    }

    /**
     * Vrai si ce lieu est celui d'un jumeau : le véhicule vient de passer dans un autre monde, sa note attend encore la
     * sauvegarde, et un second engin du même véhicule se montre là d'où il est parti (monde pas encore sauvegardé).
     * Le véhicule n'y a pas bougé.
     */
    private boolean twin(UUID id, WorldPos at) {
        Passage note = fleet.passage(id).orElse(null);
        VesselBody known = bodies.get(id);
        return note != null && at.dimension().equals(note.from()) && !at.dimension().equals(note.at().dimension())
                && known != null && valid(known) && ModCalls.ask("body location", false,
                        () -> known.location().dimension().equals(note.at().dimension()));
    }

    /** {@return le véhicule qui a ce corps, ou l'épave qui l'a laissé} */
    private Optional<FleetVessel> linked(UUID key) {
        return fleet.all().stream()
                .filter(vessel -> vessel.embodiment() != null && key.equals(vessel.embodiment().key())).findFirst();
    }

    /** Ce qu'AxionEngine dit de ses engins : redémarrage, journal après un arrêt brutal, destruction. */
    private final class Crafts implements BodyChanges {
        @Override
        public void appeared(PilotableBody body, Optional<UUID> mark, boolean loaded) {
            UUID key = body.key().orElseThrow();
            if (copied(key, body.location())) {
                // Ni l'engin du véhicule, ni celui d'un véhicule retiré qu'on efface.
                aside(key, body);
                return;
            }
            if (fleet.abandoned(key)) {
                Id world = body.location().dimension();
                if (fleet.abandoned(key, world)) {
                    // Le seul engin qu'on retire : la fiche d'un véhicule sain est partie, et il s'en allait avec elle.
                    EriniumSpace.LOGGER.warn("Removing a craft left by a removed vessel");
                    body.release();
                } else {
                    EriniumSpace.LOGGER.warn("Craft {} of a removed vessel is found in {}, where it was not known to be: held, "
                            + "not removed", key, world);
                    aside(key, body);
                }
                return;
            }
            // Ce que dit la flotte passe avant la marque : un autre véhicule a pu le prendre depuis.
            FleetVessel holder = linked(key).orElse(null);
            if (holder != null) {
                had(holder, key, body, loaded);
                return;
            }
            Stray stray = fleet.stray(key).orElse(null);
            if (stray != null) {
                nobodys(stray, key, body, loaded);
                return;
            }
            if (mark.isEmpty()) {
                // Ce qui le tenait est peut-être dans sa propre sauvegarde, et sa note a été oubliée : plus rien ne le lèverait.
                assured(body);
                return;
            }
            if (engine.isEmpty()) {
                return;
            }
            UUID id = mark.get();
            FleetVessel vessel = fleet.get(id).orElse(null);
            Embodiment link = vessel == null ? null : vessel.embodiment();
            if (vessel != null && link == null && !bodies.containsKey(id)
                    && (vessel.state() instanceof VesselState.Landed || vessel.state() instanceof VesselState.Flying)) {
                // Apparu sans que le lien ait été écrit : c'est le sien, on n'en fait pas un second.
                take(id, body, BodyCause.LOADED);
                link(AxionBridge.BODIES, id, body);
            } else if (link != null && link.wrecked() && !link.leftBehind()) {
                // Une épave à qui il ne restait rien : voilà ce qu'elle a laissé.
                fleet.update(vessel.withBody(new Embodiment(AxionBridge.BODIES, key, body.location(), true)));
                loose.put(key, body);
                free(body);
            } else if (vessel == null && fleet.unreadable() == 0 && space.simulation().damagedFiles() == 0
                    && !fleet.copies().containsKey(key)) {
                // Sa fiche n'existe plus et tout le reste se lit : personne ne le réclame, il est à lui-même.
                EriniumSpace.LOGGER.info("A craft claims to be the body of vessel {}, which no record knows: it is left free", id);
                fleet.putAside(key, new Stray(body.location(), null));
                loose.put(key, body);
                free(body);
            } else {
                // Un second engin du même véhicule, ou celui d'une fiche qui est peut-être dans ce qui ne se lit pas. Il peut
                // porter de l'énergie ou un chargement : on ne sait pas à qui il est, donc on ne l'efface pas.
                EriniumSpace.LOGGER.warn("A craft claims to be the body of vessel {}: held, not removed", id);
                fleet.putAside(key, new Stray(body.location(), DUPLICATE));
                loose.put(key, body);
                body.hold(DUPLICATE);
            }
        }

        /** L'engin d'un véhicule, ou celui que son épave a laissé. */
        private void had(FleetVessel vessel, UUID key, PilotableBody body, boolean loaded) {
            UUID id = vessel.id();
            Embodiment link = vessel.embodiment();
            if (!link.provider().equals(AxionBridge.BODIES)) {
                // Un mod en a fait le corps de ce véhicule : c'est à lui de le rendre. On sait du moins à qui il est.
                assured(body);
                return;
            }
            if (link.wrecked()) {
                if (elsewhere(key, link.at(), body.location(), loaded)) {
                    second(key, link.at(), body);
                    return;
                }
                // À lui-même, comme quand il a été laissé là.
                loose.put(key, body);
                free(body);
                follow(id, body.location());
                return;
            }
            VesselBody known = bodies.get(id);
            if (known != null && valid(known) && !inWorldOf(known, body)) {
                // Le même engin dans deux mondes : un arrêt brutal entre la sauvegarde de l'un et celle de l'autre.
                twins(vessel, known, body);
                return;
            }
            VesselBody noted = bodies.get(id);
            if (noted == null || !valid(noted)) {
                take(id, body, BodyCause.LOADED);
            }
            follow(id, body.location());
        }

        /** Un engin que plus aucun véhicule n'a : libre si une épave l'a laissé, retenu s'il a été remplacé ou dans le doute. */
        private void nobodys(Stray stray, UUID key, PilotableBody body, boolean loaded) {
            if (elsewhere(key, stray.at(), body.location(), loaded)) {
                second(key, stray.at(), body);
                return;
            }
            loose.put(key, body);
            if (stray.heldBy() == null) {
                free(body);
            } else {
                EriniumSpace.LOGGER.warn("A craft that no vessel has any more came back: held for {}, not removed",
                        stray.heldBy());
                body.hold(stray.heldBy());
            }
        }

        /**
         * Vrai si cet engin, que personne ne mène, n'est pas celui qu'on connaît mais un second exemplaire : l'autre est encore
         * là, ou celui-ci est relu du disque dans un monde où il n'a pas été laissé. Un engin qui change de monde, lui, quitte
         * le premier d'abord.
         */
        private boolean elsewhere(UUID key, WorldPos noted, WorldPos at, boolean loaded) {
            if (noted.dimension().equals(at.dimension())) {
                return false;
            }
            VesselBody known = loose.get(key);
            return loaded || known != null && valid(known);
        }

        /** Un arrêt brutal entre la sauvegarde d'un monde et celle de l'autre : immobilisé, jamais retiré. */
        private void second(UUID key, WorldPos noted, PilotableBody body) {
            EriniumSpace.LOGGER.warn("Craft {} was left in {} and is found in {}: this one is held, not removed", key,
                    noted.dimension(), body.location().dimension());
            aside(key, body);
        }

        /** Note un second exemplaire là où il est, et le tient, sauf si on l'a libéré depuis. */
        private void aside(UUID key, PilotableBody body) {
            WorldPos at = body.location();
            Stray copy = fleet.copy(key, at.dimension()).orElseGet(() -> new Stray(at, DUPLICATE));
            fleet.putCopy(key, copy.moved(at));
            if (copy.heldBy() == null) {
                free(body);
            } else {
                body.hold(copy.heldBy());
            }
        }

        /** Vrai si cet engin est un second exemplaire déjà noté dans ce monde, et non celui qu'on connaît, arrivé là depuis. */
        private boolean copied(UUID key, WorldPos at) {
            if (fleet.copy(key, at.dimension()).isEmpty()) {
                return false;
            }
            VesselBody known = linked(key).map(vessel -> bodies.get(vessel.id())).orElseGet(() -> loose.get(key));
            return known == null || !valid(known) || !in(known, at.dimension());
        }

        private boolean inWorldOf(VesselBody one, VesselBody other) {
            WorldPos at = ModCalls.ask("body location", null, one::location);
            WorldPos there = ModCalls.ask("body location", null, other::location);
            return at == null || there == null || at.dimension().equals(there.dimension());
        }

        /**
         * Deux engins portent l'identité du même véhicule, un dans chaque monde. Celui qui est où la flotte dit que le
         * véhicule est reste le corps ; l'autre est immobilisé, jamais retiré : il peut porter de l'énergie ou un
         * chargement, et c'est à un opérateur de le retirer. Sans note de passage, la flotte est celle du lien du corps.
         */
        private void twins(FleetVessel vessel, VesselBody known, PilotableBody found) {
            UUID id = vessel.id();
            Id expected = fleet.passage(id).map(note -> note.at().dimension())
                    .orElseGet(() -> vessel.embodiment() == null ? null : vessel.embodiment().at().dimension());
            Id foundIn = found.location().dimension();
            boolean keepFound = foundIn.equals(expected) && !known.location().dimension().equals(expected);
            EriniumSpace.LOGGER.warn("Two craft carry vessel {}, one in {} and one in {}: the one in {} is the body, "
                    + "the other is held, not removed", id, known.location().dimension(), foundIn,
                    keepFound ? foundIn : known.location().dimension());
            if (keepFound) {
                take(id, found, BodyCause.LOADED);
                follow(id, found.location());
                if (known instanceof PilotableBody twin) {
                    aside(found.key().orElseThrow(), twin);
                }
            } else {
                aside(found.key().orElseThrow(), found);
            }
        }

        @Override
        public void moved(UUID key, WorldPos at, boolean loaded) {
            FleetVessel vessel = linked(key).orElse(null);
            WorldPos noted = unmanned(vessel, key);
            VesselBody led = vessel == null ? null : bodies.get(vessel.id());
            // Un second exemplaire se montre : l'engin qu'on connaît, lui, n'a pas bougé.
            if (copied(key, at) || (noted != null ? elsewhere(key, noted, at, loaded)
                    : led != null && valid(led) && !in(led, at.dimension()))) {
                return;
            }
            if (vessel != null) {
                follow(vessel.id(), at);
            } else {
                place(key, at);
            }
        }

        /** {@return où a été laissé cet engin que personne ne mène, {@code null} s'il est celui d'un véhicule ou inconnu} */
        private @Nullable WorldPos unmanned(@Nullable FleetVessel holder, UUID key) {
            if (holder != null) {
                return holder.embodiment().wrecked() ? holder.embodiment().at() : null;
            }
            return fleet.stray(key).map(Stray::at).orElse(null);
        }

        @Override
        public void linkEnded(End from, @Nullable End to, String cause) {
            ended(from, to, cause);
            if (to != null) {
                ended(to, from, cause);
            }
        }

        /** Dit à un côté de l'amarrage qu'il a cédé, s'il est d'un véhicule que la flotte connaît encore. */
        private void ended(End one, @Nullable End other, String cause) {
            FleetVessel vessel = one.vessel().flatMap(fleet::get).or(() -> linked(one.key())).orElse(null);
            if (vessel == null) {
                return;
            }
            BodyLink link = known.getOrDefault(vessel.id(), new HashMap<>()).remove(one.socket());
            forgetInitiator(vessel.id(), one.socket());
            if (link == null) {
                BodyLink.Builder built = BodyLink.builder(one.socket());
                if (other != null) {
                    built.otherBody(other.key()).otherSocket(other.socket()).otherVessel(other.vessel()
                            .or(() -> linked(other.key()).map(FleetVessel::id)).orElse(null));
                }
                link = built.build();
            }
            BodyLink lost = link;
            ModCalls.tell("broken link of vessel " + vessel.id(),
                    () -> ModCalls.accepted(new VesselLinkEvent.Broken(view(vessel), lost, cause)));
        }

        @Override
        public void linkMade(End from, @Nullable End to) {
            // Un geste ou un autre mod : rien à dire, mais ce n'est pas un amarrage rétabli.
            for (End end : Arrays.asList(from, to)) {
                if (end != null) {
                    end.vessel().flatMap(fleet::get).or(() -> linked(end.key()))
                            .ifPresent(vessel -> {
                                remember(vessel.id(), end.socket());
                                if (end == from) {
                                    // L'attache part de ce bout : ses paramètres sont ceux de l'attache.
                                    initiate(vessel.id(), end.socket());
                                }
                            });
                }
            }
        }

        @Override
        public void gone(UUID key, Entity leaving, WorldPos last, boolean destroyed) {
            FleetVessel vessel = linked(key).orElse(null);
            WorldPos left = unmanned(vessel, key);
            VesselBody noted = vessel != null && left == null ? bodies.get(vessel.id()) : loose.get(key);
            Id from = Convert.dimension(leaving.level());
            Stray copy = fleet.copy(key, from).orElse(null);
            if (copy != null && (noted == null || !noted.holds(leaving))) {
                // Un second exemplaire s'en va : détruit, on l'oublie ; passé dans un autre monde, il reste ce qu'il était.
                WorldPos known = left != null ? left : vessel == null ? null : vessel.embodiment().at();
                if (destroyed || !last.dimension().equals(from)) {
                    fleet.forgetCopy(key, from);
                }
                if (!destroyed && (known == null || !known.dimension().equals(last.dimension()))) {
                    fleet.putCopy(key, copy.moved(last));
                }
                return;
            }
            if (vessel == null && left == null) {
                return;
            }
            // Un autre objet pour le même engin est déjà là : il a changé de monde, ou c'est un second exemplaire qui s'en va.
            // Le corps de l'entité qui part est lâché même si elle n'est pas retirée : un monde qui se ferme garde ses entités.
            if (noted != null && valid(noted) ? !noted.holds(leaving)
                    : left != null && !left.dimension().equals(Convert.dimension(leaving.level()))) {
                return;
            }
            if (destroyed) {
                if (vessel != null) {
                    wrecked(vessel, true);
                } else {
                    VesselServiceImpl.this.gone(key);
                }
                return;
            }
            loose.remove(key);
            if (vessel == null) {
                place(key, last);
                return;
            }
            UUID id = vessel.id();
            dropBody(id);
            missing.remove(id);
            // Ce qui tenait à lui sera dit rétabli quand son corps reviendra, pour ses partenaires comme pour lui : un
            // rechargement plus court qu'une lecture ne laisserait sinon que lui l'apprendre.
            Map<String, BodyLink> held = known.remove(id);
            if (held != null) {
                held.values().forEach(link -> link.otherVessel()
                        .ifPresent(other -> forgetLinkOnly(other, link.otherSocket())));
            }
            // Déchargé loin de sa dernière place notée : c'est là qu'il faudra le chercher.
            follow(id, last);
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
