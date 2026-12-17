package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.SpaceEventEndEvent;
import fr.eriniumgroup.space.api.event.SpaceEventStartEvent;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.EventRequest;
import fr.eriniumgroup.space.api.spaceevents.EventService;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.events.EventOverride;
import fr.eriniumgroup.space.core.events.EventRegistry;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionType;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;

/**
 * Les événements spatiaux : ce que les mods demandent et ce qui arrive seul. Les dates et la sauvegarde sont celles
 * d'{@link EventRegistry}. Fil du serveur seulement.
 *
 * <p>La période et la durée viennent du type, remplacées par ce qu'en dit un data pack. Un événement dont le type est
 * absent est gardé, et finit à son heure.
 */
final class EventServiceImpl implements EventService, EventRegistry.Listener {
    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final EventRegistry registry;
    /** L'heure d'univers au démarrage : ce qui est antérieur s'est passé sans le moteur. */
    private final double liveSince;
    /** Qui est à prévenir d'un début, pour le contenu du prototype. */
    private final Consumer<SpaceEvent> started;

    EventServiceImpl(SpaceServer space, Consumer<SpaceEvent> started) {
        this.space = space;
        this.started = started;
        this.liveSince = space.simulation().clock().time();
        this.registry = new EventRegistry(space.simulation().store(), space.simulation().worldSeed(),
                SpaceConfig.EVENT_HISTORY.get(), SpaceConfig.EVENT_CATCH_UP.get(),
                law -> types.motions().type(law).map(MotionType::version).orElse(-1));
        registry.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
        registry.all().forEach(this::upgrade);
    }

    /** Au chargement : les données écrites par une version plus ancienne du mod sont converties. */
    private void upgrade(SpaceEventImpl event) {
        SpaceEventType type = types.eventTypes.get(event.type()).orElse(null);
        if (type == null || event.data().version() >= type.dataVersion()) {
            return;
        }
        try {
            CompoundTag data = type.upgrade(Convert.tag(event.data().bytes()), event.data().version());
            registry.update(event.withData(new Blob(type.dataVersion(), Convert.bytes(data))));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Data of space event {} could not be upgraded and is kept as it is", event.id(),
                    e);
        }
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    private double now() {
        return space.simulation().clock().time();
    }

    private static SpaceEvent view(SpaceEventImpl event) {
        return new SpaceEventView(event);
    }

    private static Collection<SpaceEvent> views(List<SpaceEventImpl> events) {
        return events.stream().map(EventServiceImpl::view).toList();
    }

    private static Optional<EventOverride> override(Id type) {
        return Optional.ofNullable(Definitions.eventOverrides().get(type));
    }

    /** Fait arriver ce qui est dû, commencer et finir ce dont l'heure est venue. */
    void tick() {
        registry.advance(types.eventTypes.all().stream().map(Source::new).toList(), now(), liveSince, this);
    }

    /** Les événements en cours, tels qu'ils sont gardés. */
    List<SpaceEventImpl> running() {
        return registry.active();
    }

    int finished() {
        return registry.history().size();
    }

    /** Ce qu'un type dit de lui quand il se déclenche seul. */
    private final class Source implements EventRegistry.Source {
        private final SpaceEventType type;

        Source(SpaceEventType type) {
            this.type = type;
        }

        @Override
        public Id type() {
            return type.id();
        }

        @Override
        public double interval() {
            Optional<EventOverride> override = override(type.id());
            if (override.map(o -> !o.enabled()).orElse(false)) {
                return 0;
            }
            return override.filter(o -> o.interval().isPresent()).map(o -> o.interval().getAsDouble())
                    .orElseGet(() -> ModCalls.ask("interval of " + type.id(), 0.0, type::interval));
        }

        @Override
        public double duration() {
            return EventServiceImpl.duration(type);
        }

        @Override
        public Optional<EventRegistry.Prepared> prepare(double start, Random random, boolean catchUp) {
            try {
                EventContext context = context(start, random, catchUp);
                Anchor anchor = type.place(context).map(EventServiceImpl.this::checked).orElse(null);
                return Optional.of(new EventRegistry.Prepared(anchor,
                        new Blob(type.dataVersion(), Convert.bytes(type.data(context)))));
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Space event {} could not be prepared and is skipped", type.id(), e);
                return Optional.empty();
            }
        }
    }

    /** Celle du data pack, sinon celle du type ; {@code NaN} si le type ne sait pas la dire. */
    private static double duration(SpaceEventType type) {
        return override(type.id()).filter(o -> o.duration().isPresent()).map(o -> o.duration().getAsDouble())
                .orElseGet(() -> ModCalls.ask("duration of " + type.id(), Double.NaN, type::duration));
    }

    private EventContext context(double start, Random random, boolean catchUp) {
        Universe universe = space.universe().universe();
        return new EventContext() {
            @Override
            public MinecraftServer server() {
                return space.server();
            }

            @Override
            public Universe universe() {
                return universe;
            }

            @Override
            public double time() {
                return start;
            }

            @Override
            public Random random() {
                return random;
            }

            @Override
            public boolean catchUp() {
                return catchUp;
            }
        };
    }

    /** Le même mouvement sous sa forme courante ; des paramètres illisibles sont refusés ici. */
    private Anchor checked(Anchor at) {
        return new Anchor(at.around(), types.motions().current(at.motion()));
    }

    // Ce que le registre annonce

    @Override
    public boolean starting(SpaceEventImpl event) {
        SpaceEvent view = view(event);
        try {
            if (!ModCalls.accepted(new SpaceEventStartEvent(view))) {
                return false;
            }
        } catch (SpaceRefusedException e) {
            EriniumSpace.LOGGER.warn("Space event {} refused: {}", event.type(), e.getMessage());
            return false;
        }
        SpaceServer.guard("space event announcement", () -> started.accept(view));
        return true;
    }

    @Override
    public void ended(SpaceEventImpl event) {
        SpaceServer.guard("space event end listeners",
                () -> ModCalls.accepted(new SpaceEventEndEvent(view(event))));
    }

    // Services

    @Override
    public EventRequest request(Id type) {
        onServerThread();
        Objects.requireNonNull(type, "type");
        return new Request(types.eventTypes.get(type)
                .orElseThrow(() -> new IllegalArgumentException("unknown space event type " + type)));
    }

    private final class Request implements EventRequest {
        private final SpaceEventType type;
        private Anchor anchor;
        private CompoundTag data;
        private Double duration;
        private Double start;
        private boolean used;

        Request(SpaceEventType type) {
            this.type = type;
        }

        @Override
        public EventRequest anchor(Anchor at) {
            anchor = Objects.requireNonNull(at, "anchor");
            return this;
        }

        @Override
        public EventRequest data(CompoundTag content) {
            data = content.copy();
            return this;
        }

        @Override
        public EventRequest duration(double seconds) {
            if (!(seconds >= 0)) {
                throw new IllegalArgumentException("a duration cannot be negative, got " + seconds);
            }
            duration = seconds;
            return this;
        }

        @Override
        public EventRequest startAt(double time) {
            if (!Double.isFinite(time)) {
                throw new IllegalArgumentException("a start time must be finite, got " + time);
            }
            start = time;
            return this;
        }

        @Override
        public SpaceEvent start() {
            onServerThread();
            if (used) {
                throw new IllegalStateException("an event request is used once");
            }
            used = true;
            double now = now();
            double at = start == null ? now : start;
            UUID id = UUID.randomUUID();
            EventContext context = context(at, new Random(id.getLeastSignificantBits()), false);
            Anchor where = anchor != null ? checked(anchor)
                    : type.place(context).map(EventServiceImpl.this::checked).orElse(null);
            CompoundTag content = data != null ? data : type.data(context);
            double length = duration != null ? duration : EventServiceImpl.duration(type);
            if (!(length >= 0)) {
                throw new IllegalArgumentException("space event type " + type.id() + " has no usable duration");
            }
            SpaceEventImpl event = new SpaceEventImpl(id, type.id(), at, at + length, where,
                    new Blob(type.dataVersion(), Convert.bytes(content)), SpaceEventImpl.State.SCHEDULED);
            return view(registry.add(event, now, EventServiceImpl.this).orElseThrow(() -> Convert
                    .refused(Refused.Reason.CANCELLED, "the start of " + type.id() + " was cancelled by a mod")));
        }
    }

    @Override
    public boolean end(UUID id) {
        onServerThread();
        return registry.end(Objects.requireNonNull(id, "id"), now(), this);
    }

    @Override
    public Optional<SpaceEvent> get(UUID id) {
        onServerThread();
        return registry.get(id).map(EventServiceImpl::view);
    }

    @Override
    public Collection<SpaceEvent> active() {
        onServerThread();
        return views(registry.active());
    }

    @Override
    public Collection<SpaceEvent> scheduled() {
        onServerThread();
        return views(registry.scheduled());
    }

    @Override
    public Collection<SpaceEvent> history() {
        onServerThread();
        return views(registry.history());
    }

    @Override
    public SpaceEvent setData(UUID id, CompoundTag data) {
        onServerThread();
        SpaceEventImpl event = registry.get(Objects.requireNonNull(id, "id"))
                .filter(e -> e.state() != SpaceEventImpl.State.ENDED)
                .orElseThrow(() -> new IllegalArgumentException("no active or scheduled event " + id));
        SpaceEventType type = types.eventTypes.get(event.type()).orElse(null);
        // Sans le type, on ne sait pas sous quelle version écrire : la donnée en place est gardée.
        if (type == null) {
            throw Convert.refused(Refused.Reason.NEWER_DATA, "the mod of event type " + event.type() + " is missing");
        }
        Blob blob = Convert.refusing(() -> event.data().replacedBy(Convert.bytes(data), type.dataVersion()));
        return view(registry.setData(id, blob));
    }
}
