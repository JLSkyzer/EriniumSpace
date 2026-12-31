package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.SpaceEventEndEvent;
import fr.eriniumgroup.space.api.event.SpaceEventStartEvent;
import fr.eriniumgroup.space.api.spaceevents.EndReason;
import fr.eriniumgroup.space.api.spaceevents.EventChain;
import fr.eriniumgroup.space.api.spaceevents.EventConditions;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.EventRequest;
import fr.eriniumgroup.space.api.spaceevents.EventService;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.api.spaceevents.ScenarioProgress;
import fr.eriniumgroup.space.api.spaceevents.ScenarioStart;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.events.Carried;
import fr.eriniumgroup.space.core.events.ChainQueue;
import fr.eriniumgroup.space.core.events.EventOverride;
import fr.eriniumgroup.space.core.events.EventRegistry;
import fr.eriniumgroup.space.core.events.ScenarioRuns;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionType;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Random;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;

/**
 * Les événements spatiaux : ce que les mods demandent et ce qui arrive seul. Les dates et la sauvegarde sont celles
 * d'{@link EventRegistry}. Fil du serveur seulement.
 *
 * <p>La période et la durée viennent du type, remplacées par ce qu'en dit un data pack. Un événement dont le type est
 * absent est gardé, et finit à son heure.
 *
 * <p>Avant de commencer, il passe la limite {@code events.maxActive} puis les conditions de son type ; pendant qu'il
 * dure, ses conditions de durée et son {@code onTick} ; à sa fin, les enchaînements de son {@code onEnd}, gardés dans
 * {@link ChainQueue}. Les scénarios avancent d'après {@link ScenarioRuns}. Rien de tout cela ne sauvegarde de code.
 */
final class EventServiceImpl implements EventService, EventRegistry.Listener {
    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final EventRegistry registry;
    private final ChainQueue chains;
    private final ScenarioRuns runs;
    /**
     * L'heure d'univers au démarrage, ou celle qu'on a posée depuis : ce qui est antérieur s'est passé sans que personne
     * le vive.
     */
    private double liveSince;
    private final int startedTick;
    private int hookedTick = Integer.MIN_VALUE / 2;
    private final Map<Id, Long> skipped = new HashMap<>();
    /** Pourquoi le dernier départ de chaque événement ajouté à l'instant a été refusé. */
    private final Map<UUID, Refused.Reason> refusals = new HashMap<>();
    /** Les étapes de scénario refusées : laquelle, et à quel tick. Un redémarrage les retente aussitôt. */
    private final Map<String, Refusal> refusedSteps = new HashMap<>();

    private record Refusal(int step, int tick) {
    }
    /** Des départs demandés les uns dans les autres : une fin qui relance aussitôt ne boucle pas. */
    private int nesting;

    EventServiceImpl(SpaceServer space) {
        this.space = space;
        this.liveSince = space.simulation().clock().time();
        this.startedTick = space.server().getTickCount();
        this.registry = new EventRegistry(space.simulation().store(), space.simulation().worldSeed(),
                SpaceConfig.EVENT_HISTORY.get(), SpaceConfig.EVENT_CATCH_UP.get(),
                law -> types.motions().type(law).map(MotionType::version).orElse(-1));
        ToIntFunction<Id> laws = law -> types.motions().type(law).map(MotionType::version).orElse(-1);
        this.chains = new ChainQueue(space.simulation().store(), laws);
        this.runs = new ScenarioRuns(space.simulation().store(), laws);
        Stream.of(registry.problems(), chains.problems(), runs.problems()).flatMap(List::stream)
                .forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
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

    /**
     * Fait arriver ce qui est dû, commencer et finir ce dont l'heure est venue ; puis les conséquences des événements en
     * cours, les enchaînements et les scénarios.
     */
    /** L'heure vient d'être posée : ce qu'elle saute entre dans l'historique sans être annoncé. */
    void timeSet(double time) {
        liveSince = time;
    }

    void tick() {
        refusals.clear();
        registry.advance(types.eventTypes.all().stream().map(Source::new).toList(), now(), liveSince, this);
        int tick = space.server().getTickCount();
        if (tick - hookedTick >= SpaceConfig.EVENT_TICK_SECONDS.get() * 20) {
            hookedTick = tick;
            hooks();
        }
        followChains();
        advanceScenarios();
    }

    /** Les conditions de durée et les conséquences de chaque événement en cours. */
    private void hooks() {
        for (SpaceEventImpl listed : registry.active()) {
            // Ce qu'un événement précédent a fait peut avoir terminé celui-ci.
            SpaceEventImpl event = registry.get(listed.id())
                    .filter(e -> e.state() == SpaceEventImpl.State.ACTIVE).orElse(null);
            SpaceEventType type = event == null ? null : types.eventTypes.get(event.type()).orElse(null);
            if (type == null) {
                continue;
            }
            EventContext context = hookContext(event, now());
            // Commencé avant ce démarrage : ses conditions attendent que les joueurs aient pu revenir.
            boolean judged = event.start() > liveSince
                    || space.server().getTickCount() - startedTick >= SpaceConfig.EVENT_RESTART_GRACE.get() * 20;
            if (judged && !ModCalls.allows("whileConditions of " + type.id(), () -> EventConditions
                    .holds(type.whileConditions(), context, failed("a while condition of " + type.id())))) {
                registry.end(event.id(), now(), this, EventRegistry.EndReason.CONDITION);
                continue;
            }
            try {
                type.onTick(context, view(event));
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("onTick of space event type {} failed, the event is ended", type.id(), e);
                registry.end(event.id(), now(), this, EventRegistry.EndReason.ERROR);
            }
        }
    }

    private static Consumer<RuntimeException> failed(String what) {
        return e -> EriniumSpace.LOGGER.error("{} failed, taken as false", what, e);
    }

    /** Vrai si un événement de plus de ce type passerait le quota de son espace de noms, ou la limite commune. */
    private boolean full(Id type) {
        Map<String, Integer> quotas = EriniumSpace.registrations().eventQuotas;
        Integer own = quotas.get(type.namespace());
        if (own != null) {
            return registry.active().stream().filter(event -> event.type().namespace().equals(type.namespace()))
                    .count() >= own;
        }
        int max = SpaceConfig.EVENT_MAX_ACTIVE.get();
        return max > 0 && registry.active().stream()
                .filter(event -> !quotas.containsKey(event.type().namespace())).count() >= max;
    }

    /** Les enchaînements dont l'heure est venue ; celui dont le type manque, ou qui n'a pas de place, attend. */
    private void followChains() {
        for (ChainQueue.Link link : chains.due(now())) {
            SpaceEventType type = types.eventTypes.get(link.type()).orElse(null);
            if (type == null) {
                continue;
            }
            if (full(link.type())) {
                // Les quotas sont par espace de noms : un autre enchaînement peut encore avoir sa place.
                continue;
            }
            // Retiré d'abord : un événement instantané se termine dans l'ajout et peut en attendre un autre.
            chains.remove(link.id());
            try {
                Draft draft = new Draft(type, link.depth());
                draft.take(link.given());
                draft.prepare();
                draft.add();
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Chained space event {} could not be started and is dropped", link.type(), e);
            }
        }
    }

    private Optional<Scenario> scenario(Id id) {
        Scenario declared = Definitions.scenarios().get(id);
        return declared != null ? Optional.of(declared) : types.scenarios.get(id);
    }

    private void advanceScenarios() {
        for (ScenarioRuns.Run run : runs.all()) {
            try {
                scenario(run.scenario()).ifPresent(scenario -> advance(scenario, run.key()));
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Scenario {} failed", run.key(), e);
            }
        }
    }

    /**
     * Fait avancer un scénario tant qu'il peut : un événement instantané laisse partir l'étape suivante dans le même
     * tour, au plus autant de fois qu'il y a d'étapes.
     */
    private void advance(Scenario scenario, String key) {
        for (int turn = 0; turn <= scenario.steps().size(); turn++) {
            ScenarioRuns.Run run = runs.get(key).orElse(null);
            if (run == null) {
                return;
            }
            if (run.event() != null) {
                SpaceEventImpl current = registry.get(run.event()).orElse(null);
                if (current != null && current.state() != SpaceEventImpl.State.ENDED) {
                    return;
                }
                // Ses données ont pu changer pendant qu'il durait ; sorti de l'historique, on garde celles du départ.
                next(scenario, run, current == null ? run.last() : new Carried(current.anchor(), current.data()));
                continue;
            }
            if (run.step() >= scenario.steps().size()) {
                runs.remove(key);
                return;
            }
            if (run.readyAt() > now() || full(scenario.steps().get(run.step()).type()) || waits(run)) {
                return;
            }
            start(scenario.steps().get(run.step()), run);
            if (runs.get(key).map(after -> after.event() == null).orElse(true)) {
                return;
            }
        }
    }

    /** Cette étape ne sera retentée qu'après {@code events.scenarioRetrySeconds}. */
    private void postpone(ScenarioRuns.Run run) {
        refusedSteps.put(run.key(), new Refusal(run.step(), space.server().getTickCount()));
    }

    /** Vrai tant que le refus de cette étape est trop récent pour la retenter ({@code events.scenarioRetrySeconds}). */
    private boolean waits(ScenarioRuns.Run run) {
        Refusal refusal = refusedSteps.get(run.key());
        return refusal != null && refusal.step() == run.step()
                && space.server().getTickCount() - refusal.tick() < SpaceConfig.EVENT_SCENARIO_RETRY.get() * 20;
    }

    /** Passe à l'étape d'après, ou termine ce déroulement. */
    private void next(Scenario scenario, ScenarioRuns.Run run, Carried last) {
        int step = run.step() + 1;
        if (step >= scenario.steps().size()) {
            runs.remove(run.key());
        } else {
            runs.put(run.at(step, now() + scenario.steps().get(step).delaySeconds(), last));
        }
    }

    /** L'événement d'une étape, si son type est là et si les conditions de l'étape et du type tiennent. */
    private void start(Scenario.Step step, ScenarioRuns.Run run) {
        SpaceEventType type = types.eventTypes.get(step.type()).orElse(null);
        if (type == null) {
            return;
        }
        Draft draft = new Draft(type, 0);
        try {
            // Ce qu'on a donné au démarrage vaut pour toutes les étapes ; sinon ce que l'étape garde de la précédente.
            Carried given = run.given();
            draft.take(new Carried(given.anchor() != null ? given.anchor() : step.keepPlace() ? run.last().anchor() : null,
                    given.data() != null ? given.data() : step.keepData() ? run.last().data() : null));
            draft.prepare();
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Scenario {}: the event {} could not be prepared, tried again later", run.scenario(),
                    type.id(), e);
            postpone(run);
            return;
        }
        EventContext context = context(draft.start, new Random(draft.id.getLeastSignificantBits()), false,
                draft.anchor);
        Consumer<RuntimeException> broken = failed("the condition of a step of scenario " + run.scenario())
                .andThen(e -> postpone(run));
        if (!EventConditions.holds(List.of(step.condition()), context, broken)) {
            return;
        }
        // Noté avant l'ajout : un événement instantané se termine pendant celui-ci.
        runs.put(run.started(draft.id, new Carried(draft.anchor,
                new Blob(type.dataVersion(), Convert.bytes(draft.data)))));
        // Vide sans refus : terminé aussitôt et déjà sorti de l'historique ({@code events.history} à zéro).
        if (draft.add().isEmpty() && refusals.containsKey(draft.id)) {
            runs.put(run);
            postpone(run);
        } else {
            refusedSteps.remove(run.key());
        }
    }

    int pendingChains() {
        return chains.all().size();
    }

    /** Les événements en cours, tels qu'ils sont gardés. */
    List<SpaceEventImpl> running() {
        return registry.active();
    }

    /**
     * À quoi tiennent les événements qui restent à venir ou à finir, enchaînements en attente et scénarios compris : la
     * place d'un départ et celle que le suivant reprendra. Ce qui est fini n'en tient plus.
     */
    Stream<Anchor> anchors() {
        return Stream.of(registry.active().stream().map(SpaceEventImpl::anchor),
                registry.scheduled().stream().map(SpaceEventImpl::anchor),
                chains.all().stream().map(link -> link.given().anchor()),
                runs.all().stream().flatMap(run -> Stream.of(run.given(), run.last())).map(Carried::anchor))
                .flatMap(all -> all).filter(Objects::nonNull);
    }

    /** Combien d'enregistrements ne se lisent pas, par table. */
    void unreadable(BiConsumer<String, Integer> told) {
        told.accept("events", registry.unreadable());
        told.accept("event_chains", chains.unreadable());
        told.accept("event_scenarios", runs.unreadable());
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
        public int caughtUp() {
            Optional<EventOverride> override = override(type.id());
            return override.filter(o -> o.catchUp().isPresent()).map(o -> o.catchUp().getAsInt()).orElse(0);
        }

        @Override
        public Optional<EventRegistry.Prepared> prepare(double start, Random random, boolean catchUp) {
            try {
                EventContext context = context(start, random, catchUp, null);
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

    /** Ce que reçoivent les conditions et les conséquences d'un événement gardé. */
    private EventContext hookContext(SpaceEventImpl event, double time) {
        return context(time, new Random(event.id().getLeastSignificantBits() ^ Double.doubleToLongBits(time)),
                event.start() < liveSince, event.anchor());
    }

    private EventContext context(double start, Random random, boolean catchUp, Anchor anchor) {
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

            @Override
            public Optional<Anchor> anchor() {
                return Optional.ofNullable(anchor);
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
        if (full(event.type())) {
            EriniumSpace.LOGGER.warn("Space event {} not started: events.maxActive, or the quota of its mod, is reached",
                    event.type());
            return refused(event, Refused.Reason.LIMIT_REACHED);
        }
        SpaceEventType type = types.eventTypes.get(event.type()).orElse(null);
        if (type != null && !event.unconditional() && !allowed(type, event)) {
            skipped.merge(event.type(), 1L, Long::sum);
            return refused(event, Refused.Reason.CONDITION);
        }
        try {
            if (!ModCalls.accepted(new SpaceEventStartEvent(view(event)))) {
                return refused(event, Refused.Reason.CANCELLED);
            }
        } catch (SpaceRefusedException e) {
            EriniumSpace.LOGGER.warn("Space event {} refused: {}", event.type(), e.getMessage());
            return refused(event, Refused.Reason.CANCELLED);
        }
        return true;
    }

    private boolean refused(SpaceEventImpl event, Refused.Reason reason) {
        refusals.put(event.id(), reason);
        return false;
    }

    /** {@code canStart} puis les conditions du type ; ce qui lève refuse. */
    private boolean allowed(SpaceEventType type, SpaceEventImpl event) {
        EventContext context = hookContext(event, event.start());
        return ModCalls.allows("canStart of " + type.id(), () -> type.canStart(context))
                && ModCalls.allows("conditions of " + type.id(), () -> EventConditions.holds(type.conditions(),
                        context, failed("a condition of " + type.id())));
    }

    @Override
    public void ended(SpaceEventImpl event) {
        ended(event, EventRegistry.EndReason.EXPIRED);
    }

    @Override
    public void ended(SpaceEventImpl event, EventRegistry.EndReason reason) {
        EndReason why = EndReason.valueOf(reason.name());
        SpaceServer.guard("space event end listeners",
                () -> ModCalls.accepted(new SpaceEventEndEvent(view(event), why)));
        SpaceEventType type = types.eventTypes.get(event.type()).orElse(null);
        if (type != null) {
            SpaceServer.guard("onEnd of " + type.id(), () -> follow(type, event, why));
        }
    }

    /** Met en attente ce que la fin de cet événement entraîne. */
    private void follow(SpaceEventType type, SpaceEventImpl event, EndReason reason) {
        EventContext context = hookContext(event, now());
        List<EventChain> links = type.onEnd(context, view(event), reason);
        int depth = event.depth() + 1;
        for (EventChain link : links == null ? List.<EventChain>of() : links) {
            if (link == null || !EventConditions.holds(List.of(link.condition()), context,
                    failed("the condition of a chain of " + type.id()))) {
                continue;
            }
            if (depth > SpaceConfig.EVENT_MAX_CHAIN_DEPTH.get()) {
                EriniumSpace.LOGGER.warn("Chain of space events stopped after {}: events.maxChainDepth is reached",
                        type.id());
                return;
            }
            Carried given;
            try {
                given = carried(link.anchor(), link.data());
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Chained space event {} dropped: its place or data cannot be kept", link.type(),
                        e);
                continue;
            }
            if (!chains.add(link.type(), now() + link.delaySeconds(), depth, SpaceConfig.EVENT_MAX_PENDING.get(),
                    given)) {
                EriniumSpace.LOGGER.warn("Chained space event {} dropped: events.maxPending is reached", link.type());
                return;
            }
        }
    }

    /** La place vérifiée et les données d'un mod, telles qu'elles seront gardées. */
    private Carried carried(Optional<Anchor> anchor, Optional<CompoundTag> data) {
        return new Carried(anchor.map(this::checked).orElse(null),
                data.map(content -> new Blob(0, Convert.bytes(content))).orElse(null));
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
        private boolean unconditional;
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
        public EventRequest ignoreConditions() {
            unconditional = true;
            return this;
        }

        @Override
        public SpaceEvent start() {
            onServerThread();
            if (used) {
                throw new IllegalStateException("an event request is used once");
            }
            used = true;
            Draft draft = new Draft(type, 0);
            if (start != null) {
                draft.start = start;
            }
            draft.anchor = anchor != null ? checked(anchor) : null;
            draft.data = data;
            draft.duration = duration;
            draft.unconditional = unconditional;
            draft.prepare();
            if (nesting > SpaceConfig.EVENT_MAX_CHAIN_DEPTH.get()) {
                throw Convert.refused(Refused.Reason.LIMIT_REACHED, "space events started from the end of each other "
                        + "more than events.maxChainDepth times");
            }
            nesting++;
            try {
                return view(draft.add().orElseThrow(() -> {
                    Refused.Reason reason = refusals.getOrDefault(draft.id, Refused.Reason.CANCELLED);
                    return Convert.refused(reason, "the start of " + type.id() + " was refused: " + switch (reason) {
                        case CONDITION -> "a condition of the type is false";
                        case LIMIT_REACHED -> "events.maxActive is reached";
                        default -> "cancelled by a mod";
                    });
                }));
            } finally {
                nesting--;
            }
        }
    }

    /** Un événement à ajouter : ce qu'on n'a pas dit vient du type. */
    private final class Draft {
        private final SpaceEventType type;
        private final int depth;
        private final UUID id = UUID.randomUUID();
        private double start = now();
        private Anchor anchor;
        private CompoundTag data;
        private Double duration;
        private boolean unconditional;

        Draft(SpaceEventType type, int depth) {
            this.type = type;
            this.depth = depth;
        }

        /** Ce qu'un autre lui donne, au lieu de ce que son type dirait. */
        void take(Carried given) {
            anchor = given.anchor();
            data = given.data() == null ? null : Convert.tag(given.data().bytes());
        }

        void prepare() {
            Random random = new Random(id.getLeastSignificantBits());
            if (anchor == null) {
                anchor = type.place(context(start, random, false, null)).map(EventServiceImpl.this::checked)
                        .orElse(null);
            }
            if (data == null) {
                data = type.data(context(start, random, false, anchor));
            }
            if (duration == null) {
                duration = EventServiceImpl.duration(type);
            }
            if (!(duration >= 0)) {
                throw new IllegalArgumentException("space event type " + type.id() + " has no usable duration");
            }
        }

        /** {@return l'événement ajouté, vide s'il a été refusé ou retiré aussitôt} */
        Optional<SpaceEventImpl> add() {
            SpaceEventImpl event = new SpaceEventImpl(id, type.id(), start, start + duration, anchor,
                    new Blob(type.dataVersion(), Convert.bytes(data)), SpaceEventImpl.State.SCHEDULED)
                    .linked(depth, unconditional);
            return registry.add(event, now(), EventServiceImpl.this);
        }
    }

    @Override
    public OptionalDouble lastEnd(Id type) {
        onServerThread();
        return registry.lastEnd(Objects.requireNonNull(type, "type"));
    }

    @Override
    public long skippedByCondition(Id type) {
        onServerThread();
        return skipped.getOrDefault(Objects.requireNonNull(type, "type"), 0L);
    }

    @Override
    public SpaceEvent setEnd(UUID id, double time) {
        onServerThread();
        return view(registry.setEnd(Objects.requireNonNull(id, "id"), time));
    }

    @Override
    public ScenarioProgress startScenario(Id id, ScenarioStart start) {
        onServerThread();
        Scenario scenario = scenario(Objects.requireNonNull(id, "scenario"))
                .orElseThrow(() -> new IllegalArgumentException("unknown scenario " + id));
        String instance = Objects.requireNonNull(start, "start").instance();
        String key = ScenarioRuns.key(id, instance);
        if (runs.get(key).isPresent()) {
            throw Convert.refused(Refused.Reason.IN_USE, "scenario " + key + " is already running");
        }
        refusedSteps.remove(key);
        ScenarioRuns.Run run = new ScenarioRuns.Run(id, instance, 0, now() + scenario.steps().get(0).delaySeconds(),
                null, carried(start.anchor(), start.data()), Carried.NONE);
        if (!runs.put(run)) {
            throw Convert.refused(Refused.Reason.NEWER_DATA, "the saved progress of scenario " + key + " is unreadable");
        }
        return progress(run);
    }

    @Override
    public boolean stopScenario(Id id) {
        onServerThread();
        Objects.requireNonNull(id, "scenario");
        boolean stopped = false;
        for (ScenarioRuns.Run run : runs.all()) {
            if (run.scenario().equals(id)) {
                stopped |= stopScenario(id, run.instance());
            }
        }
        return stopped;
    }

    @Override
    public boolean stopScenario(Id id, String instance) {
        onServerThread();
        String key = ScenarioRuns.key(Objects.requireNonNull(id, "scenario"), Objects.requireNonNull(instance, "instance"));
        refusedSteps.remove(key);
        return runs.remove(key);
    }

    @Override
    public Collection<ScenarioProgress> scenarios() {
        onServerThread();
        return runs.all().stream().map(this::progress).toList();
    }

    private ScenarioProgress progress(ScenarioRuns.Run run) {
        return new ScenarioProgress(run.scenario(), run.instance(), run.step(),
                scenario(run.scenario()).map(scenario -> scenario.steps().size()).orElse(0),
                Optional.ofNullable(run.event()));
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
