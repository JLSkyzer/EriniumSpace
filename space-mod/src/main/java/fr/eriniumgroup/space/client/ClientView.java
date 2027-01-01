package fr.eriniumgroup.space.client;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import fr.eriniumgroup.space.api.client.LocalEnvironment;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.client.ClientSpace;
import fr.eriniumgroup.space.api.client.DestinationsReply;
import fr.eriniumgroup.space.api.client.EventView;
import fr.eriniumgroup.space.api.client.LocalAltitude;
import fr.eriniumgroup.space.api.client.LocalSky;
import fr.eriniumgroup.space.api.client.MeteorView;
import fr.eriniumgroup.space.api.client.MapEntry;
import fr.eriniumgroup.space.api.client.ObjectView;
import fr.eriniumgroup.space.api.client.RegionView;
import fr.eriniumgroup.space.api.client.TravelReply;
import fr.eriniumgroup.space.api.client.UniverseChangedEvent;
import fr.eriniumgroup.space.api.client.VesselView;
import fr.eriniumgroup.space.api.client.ZoneView;
import fr.eriniumgroup.space.api.damage.Integrity;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.environment.BuiltinSkyVisibility;
import fr.eriniumgroup.space.core.environment.SkyVisibility;
import fr.eriniumgroup.space.core.flight.FlightMath;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.fleet.Flight;
import fr.eriniumgroup.space.core.integrity.IntegrityMath;
import fr.eriniumgroup.space.core.integrity.IntegrityRecord.Part;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.universe.SpaceContext;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.view.ViewCodec;
import fr.eriniumgroup.space.core.view.ViewData;
import fr.eriniumgroup.space.core.view.ViewSync;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import fr.eriniumgroup.space.network.MeteorCodec;
import fr.eriniumgroup.space.network.Nbt;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.environment.Altitudes;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.common.MinecraftForge;

/**
 * La vue que le serveur donne à ce joueur, tenue à jour par différences. N'emploie aucune classe réservée au client :
 * les essais du serveur la lisent. Tout se passe sur le fil du client.
 */
public final class ClientView implements ClientSpace {
    public static final ClientView INSTANCE =
            new ClientView(SpaceNetwork::sendRequest, ClientClock::time, ClientClock::rate);

    private final Consumer<byte[]> sender;
    private final DoubleSupplier clock;
    private final List<ViewSync.Change> incoming = new ArrayList<>();
    private boolean resetting;
    private boolean received;
    private final Map<Id, String> systemText = new LinkedHashMap<>();
    private final Map<Id, String> bodyText = new LinkedHashMap<>();
    private Universe universe = empty();
    private final Map<UUID, Vessel> vessels = new LinkedHashMap<>();
    private final Map<UUID, ViewData.ObjectData> objects = new LinkedHashMap<>();
    private final Map<UUID, ViewData.RegionData> regions = new LinkedHashMap<>();
    private final Map<UUID, ViewData.EventData> events = new LinkedHashMap<>();
    private final Map<UUID, ViewData.ZoneData> zones = new LinkedHashMap<>();
    /** Les points des choses, par nom d'entrée : voir {@link ViewSync.Entry#integrity}. */
    private final Map<String, ViewData.IntegrityData> integrities = new HashMap<>();
    /** Hors des différences de vue : une météorite vit quelques secondes et a son paquet à elle. */
    private final Map<UUID, MeteorView> meteors = new LinkedHashMap<>();
    private ViewData.ViewpointData viewpoint;
    private ViewData.GroundData ground;
    private final Set<Id> brokenLaws = new HashSet<>();
    private final Altitudes altitudes = new Altitudes(id -> EriniumSpace.registrations().findAltitudeLaw(id),
            (who, error) -> {
                if (brokenLaws.add(who)) {
                    EriniumSpace.LOGGER.error("The altitude of {} is ignored: it failed; said once", who, error);
                }
            });
    private Supplier<Optional<Observation>> observer = Optional::empty;
    private final Map<LawRef, SkyVisibility> skyLaws = new HashMap<>();
    private double viewpointAt;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Map<Integer, BiConsumer<ViewData.ReplyData, Throwable>> waiting = new LinkedHashMap<>();
    private int number;

    private final DoubleSupplier rate;

    public ClientView(Consumer<byte[]> sender, DoubleSupplier clock) {
        this(sender, clock, () -> 1);
    }

    public ClientView(Consumer<byte[]> sender, DoubleSupplier clock, DoubleSupplier rate) {
        this.sender = sender;
        this.clock = clock;
        this.rate = rate;
    }

    private static Universe empty() {
        return Universes.of(List.of(), List.of(), EriniumSpace.registrations().motions()).universe();
    }

    /**
     * Un véhicule et l'instant où il a été reçu, pour prolonger une pose conduite ; pour un véhicule en vol, ce qu'on en
     * avait juste avant, pour aller de l'un à l'autre.
     */
    private record Vessel(ViewData.VesselData data, double received, ViewData.VesselData before, double beforeAt) {
    }

    /** Vrai dès que le serveur a donné sa vue : l'espace tourne chez lui. */
    boolean received() {
        return received;
    }

    /** Un paquet de différences : rien n'est appliqué avant le dernier d'une mise à jour. */
    public void receive(byte[] bytes) {
        ViewCodec.Packet packet;
        try {
            packet = ViewCodec.packet(bytes);
        } catch (UncheckedIOException e) {
            EriniumSpace.LOGGER.error("Unreadable space view from the server", e);
            return;
        }
        if (packet.reset()) {
            received = true;
            incoming.clear();
            resetting = true;
        }
        incoming.addAll(packet.changes());
        if (packet.last()) {
            apply();
        }
    }

    private void apply() {
        Set<Ref> added = new HashSet<>();
        Set<Ref> removed = new HashSet<>();
        Set<Ref> changed = new HashSet<>();
        boolean any = resetting || !incoming.isEmpty();
        boolean universeChanged = false;
        if (resetting) {
            systemText.keySet().forEach(id -> removed.add(Ref.system(id)));
            bodyText.keySet().forEach(id -> removed.add(Ref.body(id)));
            universeChanged = !removed.isEmpty();
            clearContents();
            resetting = false;
        }
        for (ViewSync.Change change : incoming) {
            ViewSync.Kind kind = change.entry().kind();
            try {
                if (kind == ViewSync.Kind.SYSTEM || kind == ViewSync.Kind.BODY) {
                    Id id = Id.parse(change.entry().id());
                    Ref ref = kind == ViewSync.Kind.BODY ? Ref.body(id) : Ref.system(id);
                    Map<Id, String> texts = kind == ViewSync.Kind.BODY ? bodyText : systemText;
                    universeChanged = true;
                    if (change.value() == null) {
                        texts.remove(id);
                        removed.add(ref);
                    } else {
                        boolean known = texts.put(id, new String(change.value(), StandardCharsets.UTF_8)) != null;
                        // Retiré par la remise à zéro puis revenu : c'est un changement, pas une disparition.
                        if (removed.remove(ref) || known) {
                            changed.add(ref);
                        } else {
                            added.add(ref);
                        }
                    }
                } else if (kind == ViewSync.Kind.GROUND) {
                    ground = change.value() == null ? null : ViewCodec.ground(change.value());
                } else if (kind == ViewSync.Kind.VIEWPOINT) {
                    viewpoint = change.value() == null ? null : ViewCodec.viewpoint(change.value());
                    viewpointAt = clock.getAsDouble();
                } else if (kind == ViewSync.Kind.INTEGRITY) {
                    put(integrities, change.entry().id(),
                            change.value() == null ? null : ViewCodec.integrity(change.value()));
                } else {
                    UUID id = UUID.fromString(change.entry().id());
                    byte[] value = change.value();
                    if (kind == ViewSync.Kind.VESSEL) {
                        Vessel old = vessels.get(id);
                        put(vessels, id, value == null ? null : new Vessel(ViewCodec.vessel(value),
                                clock.getAsDouble(), old == null ? null : old.data(),
                                old == null ? 0 : old.received()));
                    } else if (kind == ViewSync.Kind.OBJECT) {
                        put(objects, id, value == null ? null : ViewCodec.object(value));
                    } else if (kind == ViewSync.Kind.REGION) {
                        put(regions, id, value == null ? null : ViewCodec.region(value));
                    } else if (kind == ViewSync.Kind.ZONE) {
                        put(zones, id, value == null ? null : ViewCodec.zone(value));
                    } else {
                        put(events, id, value == null ? null : ViewCodec.event(value));
                    }
                }
            } catch (IllegalArgumentException | UncheckedIOException e) {
                EriniumSpace.LOGGER.error("Unreadable {} {} from the server", kind, change.entry().id(), e);
            }
        }
        incoming.clear();
        if (universeChanged) {
            rebuild();
            guard("universe listeners", () -> MinecraftForge.EVENT_BUS.post(
                    new UniverseChangedEvent(universe, added, removed, changed)));
        }
        if (any) {
            listeners.forEach(listener -> guard("view listener", listener));
        }
    }

    private static <K, T> void put(Map<K, T> map, K id, T value) {
        if (value == null) {
            map.remove(id);
        } else {
            map.put(id, value);
        }
    }

    private static void guard(String what, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Space {} failed", what, e);
        }
    }

    private void rebuild() {
        DefinitionLoader loader = EriniumSpace.registrations().loader();
        DefinitionLoader.Loaded<fr.eriniumgroup.space.core.bodies.StarSystem> systems =
                loader.loadSystems(systemText);
        DefinitionLoader.Loaded<Body> bodies = loader.loadBodies(bodyText);
        universe = Universes.of(systems.items(), bodies.items(), EriniumSpace.registrations().motions(),
                EriniumSpace.registrations().allDominanceRules()).universe();
    }

    private float pressure = Float.NaN;
    private LocalEnvironment surroundings;
    /** Combien de demandes de conditions sont ouvertes. */
    private final AtomicInteger watching = new AtomicInteger();
    private boolean vacuum;

    /** La pression que dit le serveur. */
    public void pressure(float kpa, boolean isVacuum) {
        pressure = kpa;
        vacuum = isVacuum;
    }

    public void environment(LocalEnvironment here) {
        surroundings = here;
    }

    @Override
    public Optional<LocalEnvironment> localEnvironment() {
        return watching.get() > 0 ? Optional.ofNullable(surroundings) : Optional.empty();
    }

    @Override
    public Runnable watchEnvironment() {
        watching.incrementAndGet();
        AtomicBoolean open = new AtomicBoolean(true);
        return () -> {
            if (open.getAndSet(false) && watching.decrementAndGet() == 0) {
                surroundings = null;
            }
        };
    }

    /** {@return vrai si un mod demande les conditions} */
    boolean watchingEnvironment() {
        return watching.get() > 0;
    }

    @Override
    public OptionalDouble localPressure() {
        return Float.isNaN(pressure) ? OptionalDouble.empty() : OptionalDouble.of(pressure);
    }

    /** {@return si le serveur dit que le joueur est dans le vide} */
    boolean inVacuum() {
        return vacuum;
    }

    /** {@return la pression autour du joueur, {@code NaN} si le serveur ne la dit pas} */
    float pressureKpa() {
        return pressure;
    }

    @Override
    public Optional<LocalAltitude> localAltitude() {
        if (ground == null) {
            return Optional.empty();
        }
        return universe.body(ground.body()).flatMap(body -> altitudes.read(body).map(environment ->
                new LocalAltitude(body.id(), ground.zeroY(), altitudes.law(environment.altitude()))));
    }

    /**
     * Ce que ce client voit de son monde à cet instant, que seul le code réservé au client sait lire.
     *
     * @param y           le Y du joueur
     * @param timeOfDay   la part de jour écoulée depuis midi, celle que suivent le soleil et la lumière
     * @param rain        la force de la pluie, de 0 à 1
     * @param worldFloor  le réglage des planètes et des lunes
     * @param objectFloor le réglage du reste
     */
    public record Observation(double y, double timeOfDay, double rain, double worldFloor, double objectFloor) {
    }

    /** Branche ce que le client observe ; les essais du serveur branchent le leur. */
    public void observe(Supplier<Optional<Observation>> now) {
        observer = Objects.requireNonNull(now, "observer");
    }

    @Override
    public Optional<LocalSky> localSky() {
        if (ground == null) {
            return Optional.empty();
        }
        Body body = universe.body(ground.body()).orElse(null);
        BodyEnvironment environment = body == null ? null : altitudes.read(body).orElse(null);
        Observation seen = environment == null ? null : observer.get().orElse(null);
        if (seen == null) {
            return Optional.empty();
        }
        double altitude = new LocalAltitude(body.id(), ground.zeroY(), altitudes.law(environment.altitude()))
                .metres(seen.y());
        return Optional.of(new LocalSky(body.id(), BuiltinSkyVisibility.elevation(seen.timeOfDay()),
                environment.atmosphere().pressureAt(altitude), seen.rain(), skyLaw(environment.sky()),
                seen.worldFloor(), seen.objectFloor(), altitude, seen.timeOfDay(), time(), Optional.of(universe)));
    }

    /** La loi nommée ; celle du moteur quand aucune ne l'est, ou quand elle manque ou ne se construit pas. */
    private SkyVisibility skyLaw(Optional<LawRef> reference) {
        if (reference.isEmpty()) {
            return BuiltinSkyVisibility.standard();
        }
        if (skyLaws.size() >= 1024) {
            skyLaws.clear();
        }
        return skyLaws.computeIfAbsent(reference.get(), named -> {
            try {
                return Objects.requireNonNull(EriniumSpace.registrations().findSkyLaw(named.id())
                        .orElseThrow(() -> new IllegalStateException("no mod declares the sky law " + named.id()))
                        .create(named.paramsJson()), "no law");
            } catch (RuntimeException | LinkageError error) {
                if (brokenLaws.add(named.id())) {
                    EriniumSpace.LOGGER.error("The sky of {} is ignored: it failed; said once", named.id(), error);
                }
                return BuiltinSkyVisibility.standard();
            }
        });
    }

    /** Une apparition, une position ou une disparition de météorite. */
    public void meteor(byte[] bytes) {
        MeteorCodec.Message message;
        try {
            message = MeteorCodec.read(bytes);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Unreadable meteor from the server", e);
            return;
        }
        if (message.stage() == MeteorCodec.MOVE) {
            meteors.computeIfPresent(message.id(), (id, seen) -> new MeteorView(id, seen.kind(), seen.dimension(),
                    message.position(), message.velocity(), message.tick(), message.radius(), seen.data()));
            return;
        }
        if (message.stage() == MeteorCodec.APPEAR) {
            meteors.put(message.id(), new MeteorView(message.id(), message.kind(), message.dimension(),
                    message.position(), message.velocity(), message.tick(), message.radius(), message.data()));
        } else if (meteors.remove(message.id()) == null) {
            return;
        }
        listeners.forEach(listener -> guard("view listener", listener));
    }

    @Override
    public Collection<MeteorView> meteors() {
        return List.copyOf(meteors.values());
    }

    private void clearContents() {
        systemText.clear();
        bodyText.clear();
        vessels.clear();
        objects.clear();
        regions.clear();
        events.clear();
        zones.clear();
        integrities.clear();
        viewpoint = null;
        ground = null;
    }

    /** À la déconnexion : tout est oublié, les demandes en attente échouent. */
    public void reset() {
        incoming.clear();
        resetting = false;
        received = false;
        pressure = Float.NaN;
        surroundings = null;
        vacuum = false;
        meteors.clear();
        clearContents();
        universe = empty();
        List<BiConsumer<ViewData.ReplyData, Throwable>> left = List.copyOf(waiting.values());
        waiting.clear();
        left.forEach(answer -> answer.accept(null, new IllegalStateException("disconnected")));
    }

    // Demandes

    private <T> CompletionStage<T> ask(UUID vessel, Optional<Destination> to,
            java.util.function.Function<ViewData.ReplyData, T> read) {
        CompletableFuture<T> answer = new CompletableFuture<>();
        int asked = ++number;
        waiting.put(asked, (reply, error) -> {
            if (error != null) {
                answer.completeExceptionally(error);
            } else {
                answer.complete(read.apply(reply));
            }
        });
        sender.accept(ViewCodec.encode(new ViewData.RequestData(asked, vessel, to)));
        return answer.minimalCompletionStage();
    }

    public void reply(byte[] bytes) {
        ViewData.ReplyData reply;
        try {
            reply = ViewCodec.reply(bytes);
        } catch (UncheckedIOException e) {
            EriniumSpace.LOGGER.error("Unreadable space reply from the server", e);
            return;
        }
        BiConsumer<ViewData.ReplyData, Throwable> answer = waiting.remove(reply.number());
        if (answer != null) {
            guard("reply", () -> answer.accept(reply, null));
        }
    }

    @Override
    public CompletionStage<DestinationsReply> requestDestinations(UUID vessel) {
        return ask(vessel, Optional.empty(), reply -> new DestinationsReply(
                reply.entries().stream().map(ClientView::entry).toList(), reply.refusal()));
    }

    @Override
    public CompletionStage<TravelReply> requestTravel(UUID vessel, Destination to) {
        return ask(vessel, Optional.of(to), reply -> new TravelReply(reply.refusal()));
    }

    private static MapEntry entry(ViewData.DestinationData data) {
        return new MapEntry() {
            @Override
            public Destination destination() {
                return data.destination();
            }

            @Override
            public Label name() {
                return data.name();
            }

            @Override
            public Optional<Anchor> anchor() {
                return data.anchor();
            }

            @Override
            public double duration() {
                return data.duration();
            }

            @Override
            public CompoundTag data() {
                return Nbt.read(data.data());
            }
        };
    }

    // Lectures

    @Override
    public Universe universe() {
        return universe;
    }

    @Override
    public double time() {
        return clock.getAsDouble();
    }

    @Override
    public double timeRate() {
        return rate.getAsDouble();
    }

    @Override
    public Optional<Pose> poseOf(Anchor anchor, double time) {
        return Optional.ofNullable(EriniumSpace.registrations().motions().at(anchor,
                new SpaceContext(universe, time, places)));
    }

    @Override
    public Runnable listen(Runnable changed) {
        listeners.add(changed);
        return () -> listeners.remove(changed);
    }

    @Override
    public Optional<Pose> viewpoint() {
        ViewData.ViewpointData view = viewpoint;
        if (view == null) {
            return Optional.empty();
        }
        double now = clock.getAsDouble();
        if (view.follows().isPresent()) {
            return poseOf(view.follows().get(), now);
        }
        if (view.anchor().isPresent()) {
            return Optional.ofNullable(EriniumSpace.registrations().motions().at(view.anchor().get(),
                    new SpaceContext(universe, now, places)));
        }
        return view.pose().map(pose -> later(pose, now - viewpointAt));
    }

    private static Pose later(Pose pose, double seconds) {
        double ahead = Math.max(0, Math.min(ClientClock.extrapolation(), seconds));
        return new Pose(pose.position().plus(pose.velocity().scale(ahead)), pose.orientation(), pose.velocity(),
                pose.angularVelocity());
    }

    @Override
    public Optional<Pose> poseOf(Ref ref) {
        return poseOf(ref, clock.getAsDouble());
    }

    @Override
    public Optional<Pose> poseOf(Ref ref, double time) {
        return new SpaceContext(universe, time, places).poseOf(ref);
    }

    /** Ce que le serveur fait chez lui, avec ce que ce client connaît. */
    private final SpaceContext.Places places = new SpaceContext.Places() {
        @Override
        public Optional<Pose> ref(Ref ref, MotionContext context) {
            UUID id;
            try {
                id = UUID.fromString(ref.key());
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
            if (ref.kind().equals(Ref.VESSEL)) {
                return pose(vessels.get(id), context);
            }
            if (ref.kind().equals(Ref.OBJECT)) {
                return Optional.ofNullable(objects.get(id)).flatMap(object -> at(object.anchor(), context));
            }
            if (ref.kind().equals(Ref.REGION)) {
                return Optional.ofNullable(regions.get(id)).flatMap(ViewData.RegionData::anchor)
                        .flatMap(anchor -> at(anchor, context));
            }
            return Optional.empty();
        }

        @Override
        public Optional<Pose> destination(Destination destination, MotionContext context) {
            try {
                // Les deux lieux du moteur qui lisent les astres : ceux que ce client connaît.
                if (destination.type().equals(Destination.ORBIT)) {
                    return universe.body(Id.parse(destination.key()))
                            .flatMap(body -> at(Flight.lowOrbit(body), context));
                }
                if (destination.type().equals(Destination.SURFACE)) {
                    return destination.asSurface().flatMap(point -> universe.body(point.body()))
                            .flatMap(body -> at(Flight.lowOrbit(body), context));
                }
                DestinationType type = EriniumSpace.registrations().destinationType(destination.type()).orElse(null);
                return type == null ? Optional.empty()
                        : type.anchor(destination.key(), context).flatMap(anchor -> at(anchor, context));
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.debug("Destination {} has no pose here", destination.type(), e);
                return Optional.empty();
            }
        }
    };

    private static Optional<Pose> at(Anchor anchor, MotionContext context) {
        return Optional.ofNullable(EriniumSpace.registrations().motions().at(anchor, context));
    }

    private Optional<Pose> pose(Vessel vessel, MotionContext context) {
        if (vessel == null || vessel.data().state().isEmpty()) {
            return Optional.empty();
        }
        VesselState state = vessel.data().state().get();
        if (state instanceof VesselState.Driven driven) {
            return Optional.of(later(driven.pose(), context.time() - vessel.received()));
        }
        if (state instanceof VesselState.Flying flying) {
            state = between(vessel, flying, context.time());
        }
        FleetVessel record = new FleetVessel(vessel.data().id(), vessel.data().type(), null,
                vessel.data().name().orElseGet(() -> Label.literal("")), state, List.of(), new Blob(0, new byte[0]),
                Map.of(), Map.of(), null);
        return Flight.pose(record, context, EriniumSpace.registrations().motions(), this::leg);
    }

    /** La place d'un véhicule en vol entre les deux derniers états reçus, jamais au-delà du dernier. */
    private static VesselState between(Vessel vessel, VesselState.Flying last, double time) {
        if (vessel.before() == null || !(vessel.before().state().orElse(null) instanceof VesselState.Flying before)
                || !before.around().equals(last.around())) {
            return last;
        }
        Vec3d offset = FlightMath.between(before.offset(), last.offset(), time - vessel.received(),
                vessel.received() - vessel.beforeAt());
        return new VesselState.Flying(last.around(), offset, last.orientation(), last.velocity(), last.at());
    }

    private Optional<Pose> leg(VesselState.Travelling leg, double time, MotionContext context) {
        TrajectoryPlanner planner = EriniumSpace.registrations().planner(leg.planner()).orElse(null);
        if (planner == null || planner.version() != leg.version()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(planner.position(leg, time, context));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.debug("Planner {} has no pose here", leg.planner(), e);
            return Optional.empty();
        }
    }

    @Override
    public Collection<VesselView> vessels() {
        return vessels.values().stream().map(vessel -> view(vessel.data())).toList();
    }

    /** Les points de cette chose maintenant, si le serveur nous les dit : il n'envoie rien pendant qu'ils reviennent. */
    private Optional<Integrity> integrity(Ref thing) {
        ViewData.IntegrityData data = integrities.get(ViewSync.Entry.integrity(thing).id());
        double time = clock.getAsDouble();
        return data == null ? Optional.empty() : Optional.of(new Integrity(time, data.components().stream()
                .map(part -> new Integrity.Component(part.name(),
                        IntegrityMath.points(new Part(part.points(), part.max(), part.since(), part.hitAt()), part.max(),
                                part.perSecond(), part.delaySeconds(), time),
                        part.max(), part.vital(), part.perSecond(), part.delaySeconds(),
                        Double.isInfinite(part.hitAt()) ? OptionalDouble.empty() : OptionalDouble.of(part.hitAt())))
                .toList()));
    }

    private VesselView view(ViewData.VesselData data) {
        return new VesselView() {
            @Override
            public UUID id() {
                return data.id();
            }

            @Override
            public Id type() {
                return data.type();
            }

            @Override
            public Optional<Owner> owner() {
                return data.owner();
            }

            @Override
            public Optional<Label> name() {
                return data.name();
            }

            @Override
            public Optional<VesselState> state() {
                return data.state();
            }

            @Override
            public List<CrewMember> crew() {
                return data.crew();
            }

            @Override
            public CompoundTag clientData() {
                return Nbt.read(data.clientData());
            }

            @Override
            public Optional<CompoundTag> attachmentData(Id key) {
                return Optional.ofNullable(data.attachments().get(key)).map(Nbt::read);
            }

            @Override
            public Optional<Integrity> integrity() {
                return ClientView.this.integrity(Ref.vessel(data.id()));
            }
        };
    }

    @Override
    public Collection<ObjectView> objects() {
        return objects.values().stream().map(this::view).toList();
    }

    private ObjectView view(ViewData.ObjectData data) {
        return new ObjectView() {
            @Override
            public UUID id() {
                return data.id();
            }

            @Override
            public Id type() {
                return data.type();
            }

            @Override
            public Anchor anchor() {
                return data.anchor();
            }

            @Override
            public Optional<Owner> owner() {
                return data.owner();
            }

            @Override
            public double radius() {
                return data.radius();
            }

            @Override
            public double expiresAt() {
                return data.expiresAt();
            }

            @Override
            public Optional<Integrity> integrity() {
                return ClientView.this.integrity(Ref.object(data.id()));
            }

            @Override
            public CompoundTag clientData() {
                return Nbt.read(data.clientData());
            }
        };
    }

    @Override
    public Collection<RegionView> regions() {
        return regions.values().stream().map(this::view).toList();
    }

    private RegionView view(ViewData.RegionData data) {
        return new RegionView() {
            @Override
            public UUID id() {
                return data.id();
            }

            @Override
            public Id type() {
                return data.type();
            }

            @Override
            public Id dimension() {
                return data.dimension();
            }

            @Override
            public List<Box> boxes() {
                return data.boxes();
            }

            @Override
            public Optional<Owner> owner() {
                return data.owner();
            }

            @Override
            public Label name() {
                return data.name();
            }

            @Override
            public Optional<Anchor> anchor() {
                return data.anchor();
            }

            @Override
            public CompoundTag clientData() {
                return Nbt.read(data.clientData());
            }

            @Override
            public Optional<byte[]> miniature() {
                return data.miniature().map(byte[]::clone);
            }

            @Override
            public Optional<Integrity> integrity() {
                return ClientView.this.integrity(Ref.region(data.id()));
            }
        };
    }

    @Override
    public Collection<ZoneView> zones() {
        return zones.values().stream().map(ClientView::view).toList();
    }

    private static ZoneView view(ViewData.ZoneData data) {
        return new ZoneView() {
            @Override
            public UUID id() {
                return data.id();
            }

            @Override
            public Id type() {
                return data.type();
            }

            @Override
            public Optional<Owner> owner() {
                return data.owner();
            }

            @Override
            public Anchor anchor() {
                return data.anchor();
            }

            @Override
            public Id shapeType() {
                return data.shape();
            }

            @Override
            public String shapeParams() {
                return data.shapeParams();
            }

            @Override
            public Optional<ZoneShape> shape() {
                return EriniumSpace.registrations().zoneShape(data.shape()).flatMap(factory -> {
                    try {
                        return Optional.of(factory.read(data.shapeParams()));
                    } catch (RuntimeException e) {
                        return Optional.empty();
                    }
                });
            }

            @Override
            public CompoundTag clientData() {
                return Nbt.read(data.clientData());
            }
        };
    }

    @Override
    public Collection<EventView> events() {
        return events.values().stream().map(ClientView::view).toList();
    }

    private static EventView view(ViewData.EventData data) {
        return new EventView() {
            @Override
            public UUID id() {
                return data.id();
            }

            @Override
            public Id type() {
                return data.type();
            }

            @Override
            public double start() {
                return data.start();
            }

            @Override
            public double end() {
                return data.end();
            }

            @Override
            public Optional<Anchor> anchor() {
                return data.anchor();
            }

            @Override
            public CompoundTag clientData() {
                return Nbt.read(data.clientData());
            }
        };
    }
}
