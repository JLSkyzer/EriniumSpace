package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.event.SpaceEventEndEvent;
import fr.eriniumgroup.space.api.event.SpaceEventStartEvent;
import fr.eriniumgroup.space.api.spaceevents.EndReason;
import fr.eriniumgroup.space.api.spaceevents.EventChain;
import fr.eriniumgroup.space.api.spaceevents.EventCondition;
import fr.eriniumgroup.space.api.spaceevents.EventConditions;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.EventService;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.api.spaceevents.ScenarioProgress;
import fr.eriniumgroup.space.api.spaceevents.ScenarioStart;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.time.UniverseClock;
import fr.eriniumgroup.space.server.ScenarioLoader;
import fr.eriniumgroup.space.server.SpaceServer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Conditions, conséquences, enchaînements, scénarios et rattrapage des événements, par la seule API (et le redémarrage
 * du service). Chaque essai a son lot : ils changent des réglages, l'heure d'univers ou l'état des événements.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class EventConditionGameTests {

    /** Un type dont l'essai règle la conduite ; rien n'arrive seul tant que sa période reste nulle. */
    static final class Probe implements SpaceEventType {
        final Id id;
        double interval;
        double duration = 100;
        boolean can = true;
        List<EventCondition> wanted = List.of();
        boolean keeps = true;
        boolean tickThrows;
        boolean endThrows;
        boolean canThrows;
        boolean restarts;
        boolean placeThrows;
        int places;
        List<EventChain> chains = List.of();
        final List<UUID> ticked = new ArrayList<>();
        final List<EndReason> ends = new ArrayList<>();
        /** Sa place habituelle. */
        String home = "eriniumspace:home";

        Probe(String name) {
            this(new Id(EriniumSpace.ID, "test_" + name));
        }

        Probe(Id id) {
            this.id = id;
        }

        Probe reset() {
            interval = 0;
            duration = 100;
            can = true;
            wanted = List.of();
            keeps = true;
            tickThrows = false;
            endThrows = false;
            canThrows = false;
            restarts = false;
            placeThrows = false;
            places = 0;
            chains = List.of();
            ticked.clear();
            ends.clear();
            home = "eriniumspace:home";
            return this;
        }

        @Override
        public Id id() {
            return id;
        }

        @Override
        public double interval() {
            return interval;
        }

        @Override
        public double duration() {
            return duration;
        }

        @Override
        public Optional<Anchor> place(EventContext context) {
            places++;
            if (placeThrows) {
                throw new IllegalStateException("place broken on purpose");
            }
            return Optional.of(new Anchor(Ref.body(Id.parse(home)), Motion.still()));
        }

        @Override
        public boolean canStart(EventContext context) {
            if (canThrows) {
                throw new IllegalStateException("canStart broken on purpose");
            }
            return can;
        }

        @Override
        public List<EventCondition> conditions() {
            return wanted;
        }

        @Override
        public List<EventCondition> whileConditions() {
            return List.of(context -> keeps);
        }

        @Override
        public void onTick(EventContext context, SpaceEvent event) {
            if (tickThrows) {
                throw new IllegalStateException("onTick broken on purpose");
            }
            ticked.add(event.id());
        }

        @Override
        public List<EventChain> onEnd(EventContext context, SpaceEvent event, EndReason reason) {
            ends.add(reason);
            if (endThrows) {
                throw new IllegalStateException("onEnd broken on purpose");
            }
            if (restarts) {
                SpaceApi.require(context.server()).events().start(id);
            }
            return chains;
        }
    }

    private static final Probe WAIT = new Probe("wait");
    private static final Probe SPARSE = new Probe("sparse");
    private static final Probe HELD = new Probe("held");
    private static final Probe FIRST = new Probe("first");
    private static final Probe SECOND = new Probe("second");
    private static final Probe LOOP = new Probe("loop");
    private static final Probe RECURSE = new Probe("recurse");
    private static final Probe BROKEN = new Probe("broken");
    private static final Probe CATCH = new Probe("catch");
    private static final Probe PLENTY = new Probe("plenty");
    private static final Probe ORPHAN = new Probe("orphan");
    private static final Probe AFTER = new Probe("after");
    private static final Probe STEP_A = new Probe("step_a");
    private static final Probe STEP_B = new Probe("step_b");

    private static final Id SCENARIO = new Id(EriniumSpace.ID, "test_scenario");
    private static final Id PACK = new Id(EriniumSpace.ID, "test_pack");
    private static boolean secondStepAllowed = true;
    private static final Id BROKEN_SCENARIO = new Id(EriniumSpace.ID, "test_broken_scenario");
    private static int brokenConditionTries;

    /** Les événements de cet espace de noms ont leur propre quota. */
    private static final Probe OWN = new Probe(new Id("eriniumspace_quota", "own"));

    private static final Probe RUN_A = new Probe("run_a");
    private static final Probe RUN_B = new Probe("run_b");
    private static final Probe LONG = new Probe("long");
    private static final Probe LINK_A = new Probe("link_a");
    private static final Probe LINK_B = new Probe("link_b");
    private static final Id KEEPING = new Id(EriniumSpace.ID, "test_keeping");
    private static final Id TWICE = new Id(EriniumSpace.ID, "test_twice");

    static void declare(RegisterSpaceEvent event) {
        event.eventType(OWN);
        event.eventQuota(OWN.id.namespace(), 2);
        Stream.of(WAIT, SPARSE, HELD, FIRST, SECOND, LOOP, RECURSE, BROKEN, CATCH, PLENTY, ORPHAN, AFTER, STEP_A,
                STEP_B).forEach(event::eventType);
        event.scenario(new Scenario(SCENARIO, List.of(new Scenario.Step(STEP_A.id, 0),
                new Scenario.Step(STEP_B.id, 50, context -> secondStepAllowed))));
        event.scenario(new Scenario(KEEPING, List.of(new Scenario.Step(RUN_A.id, 0),
                new Scenario.Step(RUN_B.id, 0).keepingPlace().keepingData())));
        event.scenario(new Scenario(TWICE, List.of(new Scenario.Step(RUN_A.id, 0))));
        Stream.of(RUN_A, RUN_B, LONG, LINK_A, LINK_B).forEach(event::eventType);
        event.eventCondition(new Id(EriniumSpace.ID, "test_flag"), value -> {
            boolean flag = value.getAsBoolean();
            return context -> flag;
        });
        event.scenario(new Scenario(BROKEN_SCENARIO, List.of(new Scenario.Step(STEP_B.id, 0, context -> {
            brokenConditionTries++;
            throw new IllegalStateException("step condition broken on purpose");
        }))));
    }

    private static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    private static EventService events(GameTestHelper helper) {
        return space(helper).events();
    }

    private static List<SpaceEvent> running(GameTestHelper helper, Probe type) {
        return events(helper).active().stream().filter(e -> e.type().equals(type.id)).toList();
    }

    private static List<SpaceEvent> everything(GameTestHelper helper, Probe type) {
        return Stream.concat(events(helper).active().stream(), events(helper).history().stream())
                .filter(e -> e.type().equals(type.id)).toList();
    }

    private static void stopAll(GameTestHelper helper, Probe... types) {
        for (Probe type : types) {
            running(helper, type).forEach(e -> events(helper).end(e.id()));
        }
    }

    private static String refusal(Runnable start) {
        try {
            start.run();
            return "";
        } catch (SpaceRefusedException e) {
            return e.reason().path();
        }
    }

    private static double now() {
        return SpaceServer.get().simulation().clock().time();
    }

    private static void advance(double universeSeconds) {
        UniverseClock clock = SpaceServer.get().simulation().clock();
        clock.advance(universeSeconds / Math.max(clock.rate(), 1e-9));
    }

    @GameTest(template = "empty", batch = "eventwait")
    public static void anEventWaitsForItsCondition(GameTestHelper helper) {
        EventService events = events(helper);
        WAIT.reset();
        boolean[] ready = {false};
        List<UUID> announced = new ArrayList<>();
        Consumer<SpaceEventStartEvent> starts = e -> {
            if (e.spaceEvent().type().equals(WAIT.id)) {
                announced.add(e.spaceEvent().id());
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, SpaceEventStartEvent.class, starts);
        WAIT.wanted = List.of(context -> ready[0]);
        long skipped = events.skippedByCondition(WAIT.id);
        helper.assertTrue(refusal(() -> events.start(WAIT.id)).equals("condition"), "a false condition did not refuse");
        WAIT.wanted = List.of();
        WAIT.can = false;
        helper.assertTrue(refusal(() -> events.start(WAIT.id)).equals("condition"), "canStart was not asked");
        helper.assertTrue(running(helper, WAIT).isEmpty() && announced.isEmpty(), "a refused event left something");
        helper.assertTrue(events.skippedByCondition(WAIT.id) == skipped + 2, "the skips are not counted");
        SpaceEvent forced = events.request(WAIT.id).ignoreConditions().start();
        helper.assertTrue(forced.state() == SpaceEvent.State.ACTIVE, "ignoreConditions was not heard");
        events.end(forced.id());
        WAIT.can = true;
        WAIT.wanted = List.of(context -> ready[0]);
        ready[0] = true;
        events.end(events.start(WAIT.id).id());
        MinecraftForge.EVENT_BUS.unregister(starts);
        WAIT.reset();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eventsparse", timeoutTicks = 300)
    public static void aSkippedInstanceIsCountedAndRetried(GameTestHelper helper) {
        EventService events = events(helper);
        SPARSE.reset();
        SPARSE.interval = 10;
        SPARSE.duration = 1000;
        SPARSE.can = false;
        long[] skipped = {events.skippedByCondition(SPARSE.id)};
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> advance(25))
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(events.skippedByCondition(SPARSE.id) > skipped[0], "nothing was counted");
                    helper.assertTrue(running(helper, SPARSE).isEmpty(), "it started although it cannot");
                    SPARSE.can = true;
                    advance(10);
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(!running(helper, SPARSE).isEmpty(), "not tried again at the next period");
                    SPARSE.reset();
                    stopAll(helper, SPARSE);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventheld", timeoutTicks = 400)
    public static void anEventEndsWhenItsWhileConditionTurnsFalse(GameTestHelper helper) {
        EventService events = events(helper);
        Settings.reset();
        HELD.reset();
        UUID[] held = new UUID[1];
        List<EndReason> heard = new ArrayList<>();
        Consumer<SpaceEventEndEvent> ends = e -> {
            if (e.spaceEvent().type().equals(HELD.id)) {
                heard.add(e.reason());
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, SpaceEventEndEvent.class, ends);
        helper.startSequence()
                .thenExecute(() -> held[0] = events.start(HELD.id).id())
                .thenIdle(45)
                .thenExecute(() -> {
                    helper.assertTrue(HELD.ticked.contains(held[0]), "onTick was never called");
                    helper.assertTrue(running(helper, HELD).size() == 1, "ended although its condition holds");
                    HELD.keeps = false;
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, HELD).isEmpty(), "still running with a false condition");
                    helper.assertTrue(heard.equals(List.of(EndReason.CONDITION))
                            && HELD.ends.equals(List.of(EndReason.CONDITION)), "wrong reason: " + heard);
                    // Après un redémarrage, les joueurs ont le temps de revenir.
                    HELD.keeps = true;
                    held[0] = events.start(HELD.id).id();
                    SpaceServer.get().restartEvents();
                    HELD.keeps = false;
                })
                .thenIdle(45)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, HELD).size() == 1, "judged during the grace after a restart");
                    Settings.hold(SpaceConfig.EVENT_RESTART_GRACE, 0);
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "setting"))
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, HELD).isEmpty(), "never judged after the grace");
                    Settings.release(SpaceConfig.EVENT_RESTART_GRACE);
                    MinecraftForge.EVENT_BUS.unregister(ends);
                    HELD.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventchain", timeoutTicks = 400)
    public static void aChainStartsTheNextEventAfterItsDelay(GameTestHelper helper) {
        EventService events = events(helper);
        FIRST.reset();
        SECOND.reset();
        int[] waiting = new int[1];
        helper.startSequence()
                .thenExecute(() -> {
                    // Une condition fausse à la fin : rien ne suit.
                    FIRST.chains = List.of(new EventChain(SECOND.id, 0, context -> false));
                    waiting[0] = SpaceServer.get().pendingEventChains();
                    events.end(events.start(FIRST.id).id());
                    helper.assertTrue(SpaceServer.get().pendingEventChains() == waiting[0], "a false chain is kept");
                    FIRST.chains = List.of(new EventChain(SECOND.id, 30));
                    events.end(events.start(FIRST.id).id());
                    helper.assertTrue(SpaceServer.get().pendingEventChains() == waiting[0] + 1, "nothing waits");
                    SpaceServer.get().restartEvents();
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, SECOND).isEmpty(), "started before its delay");
                    helper.assertTrue(SpaceServer.get().pendingEventChains() == waiting[0] + 1,
                            "the restart lost the chain");
                    advance(40);
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, SECOND).size() == 1, "the next event did not start");
                    helper.assertTrue(SpaceServer.get().pendingEventChains() == waiting[0], "the chain stays");
                    FIRST.reset();
                    stopAll(helper, SECOND);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventloop", timeoutTicks = 500)
    public static void aChainCannotLoopForever(GameTestHelper helper) {
        EventService events = events(helper);
        Settings.reset();
        LOOP.reset();
        RECURSE.reset();
        Settings.hold(SpaceConfig.EVENT_MAX_CHAIN_DEPTH, 3);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "setting"))
                .thenIdle(2)
                .thenExecute(() -> {
                    LOOP.duration = 0;
                    LOOP.chains = List.of(new EventChain(LOOP.id, 0));
                    events.start(LOOP.id);
                    RECURSE.duration = 0;
                    RECURSE.restarts = true;
                    events.start(RECURSE.id);
                    helper.assertTrue(RECURSE.ends.size() == 4,
                            "an end that restarts at once ran " + RECURSE.ends.size() + " times");
                })
                .thenIdle(150)
                .thenExecute(() -> {
                    helper.assertTrue(LOOP.ends.size() == 4, "the chain ran " + LOOP.ends.size() + " times");
                    Settings.release(SpaceConfig.EVENT_MAX_CHAIN_DEPTH);
                    LOOP.reset();
                    RECURSE.reset();
                })
                .thenSucceed();
    }

    /** Un mod qui déclare son quota ne prend pas sur les événements des autres. */
    @GameTest(template = "empty", batch = "eventquota", timeoutTicks = 200)
    public static void aModHasItsOwnQuota(GameTestHelper helper) {
        EventService events = events(helper);
        Settings.reset();
        WAIT.reset();
        OWN.reset();
        helper.startSequence()
                .thenExecute(() -> {
                    events.start(WAIT.id);
                    // 1, et non le nombre d'événements en cours : ceux d'un autre essai peuvent finir pendant l'attente.
                    Settings.hold(SpaceConfig.EVENT_MAX_ACTIVE, 1);
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "setting"))
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertTrue(refusal(() -> events.start(WAIT.id)).equals("limit_reached"), "the shared limit");
                    String own = refusal(() -> events.start(OWN.id)) + " " + refusal(() -> events.start(OWN.id)) + " "
                            + refusal(() -> events.start(OWN.id));
                    running(helper, OWN).forEach(event -> events.end(event.id()));
                    running(helper, WAIT).forEach(event -> events.end(event.id()));
                    Settings.release(SpaceConfig.EVENT_MAX_ACTIVE);
                    OWN.reset();
                    WAIT.reset();
                    helper.assertTrue(own.endsWith("limit_reached") && own.indexOf("limit_reached")
                            == own.length() - "limit_reached".length(), "the own quota of two: " + own);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventmax", timeoutTicks = 400)
    public static void maxActiveIsEnforced(GameTestHelper helper) {
        EventService events = events(helper);
        Settings.reset();
        WAIT.reset();
        FIRST.reset();
        SECOND.reset();
        UUID[] first = new UUID[1];
        helper.startSequence()
                .thenExecute(() -> {
                    events.start(WAIT.id);
                    first[0] = events.start(FIRST.id).id();
                    FIRST.chains = List.of(new EventChain(SECOND.id, 0));
                    Settings.hold(SpaceConfig.EVENT_MAX_ACTIVE, events.active().size() - 1);
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "setting"))
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertTrue(refusal(() -> events.start(WAIT.id)).equals("limit_reached"),
                            "one more than the limit");
                    helper.assertTrue(running(helper, WAIT).size() == 1, "the refused one was kept");
                    // La place que FIRST libère ne suffit pas : la limite est d'un de moins que ce qui courait.
                    events.end(first[0]);
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, SECOND).isEmpty(), "a chain went over the limit");
                    Settings.release(SpaceConfig.EVENT_MAX_ACTIVE);
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "setting"))
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, SECOND).size() == 1, "the chain did not wait for a place");
                    FIRST.reset();
                    stopAll(helper, WAIT, SECOND);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventmissing", timeoutTicks = 200)
    public static void aTypeRemovedByAModKeepsItsPendingChain(GameTestHelper helper) {
        EventService events = events(helper);
        ORPHAN.reset();
        ORPHAN.chains = List.of(new EventChain(new Id(EriniumSpace.ID, "test_absent"), 0));
        int[] waiting = {SpaceServer.get().pendingEventChains()};
        events.end(events.start(ORPHAN.id).id());
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> {
                    SpaceServer.get().restartEvents();
                    helper.assertTrue(SpaceServer.get().pendingEventChains() == waiting[0] + 1,
                            "the chain of an absent type is gone");
                    ORPHAN.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventhooks", timeoutTicks = 200)
    public static void anEventTypeThatThrowsInAHookIsLoggedAndEnded(GameTestHelper helper) {
        EventService events = events(helper);
        BROKEN.reset();
        BROKEN.canThrows = true;
        helper.assertTrue(refusal(() -> events.start(BROKEN.id)).equals("condition"), "a throwing canStart lets it go");
        BROKEN.reset();
        BROKEN.wanted = List.of(context -> {
            throw new IllegalStateException("condition broken on purpose");
        });
        helper.assertTrue(refusal(() -> events.start(BROKEN.id)).equals("condition"), "a throwing condition passes");
        BROKEN.reset();
        BROKEN.endThrows = true;
        SpaceEvent quiet = events.start(BROKEN.id);
        helper.assertTrue(events.end(quiet.id()), "a throwing onEnd reached the caller");
        BROKEN.reset();
        UUID broken = events.start(BROKEN.id).id();
        BROKEN.tickThrows = true;
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(events.get(broken).orElseThrow().state() == SpaceEvent.State.ENDED,
                            "a broken event still runs");
                    helper.assertTrue(BROKEN.ends.equals(List.of(EndReason.ERROR)), "wrong reason: " + BROKEN.ends);
                    BROKEN.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventscenario", timeoutTicks = 600)
    public static void aScenarioProgressesAndSurvivesARestart(GameTestHelper helper) {
        EventService events = events(helper);
        STEP_A.reset();
        STEP_B.reset();
        events.stopScenario(SCENARIO);
        secondStepAllowed = false;
        UUID[] step = new UUID[1];
        ScenarioProgress started = events.startScenario(SCENARIO);
        helper.assertTrue(started.step() == 0 && started.steps() == 2 && started.event().isEmpty(), "" + started);
        helper.assertTrue(refusal(() -> events.startScenario(SCENARIO)).equals("in_use"), "started twice");
        boolean unknown = false;
        try {
            events.startScenario(new Id(EriniumSpace.ID, "nothing"));
        } catch (IllegalArgumentException e) {
            unknown = true;
        }
        helper.assertTrue(unknown, "an unknown scenario was started");
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> {
                    step[0] = progress(helper, SCENARIO).event().orElse(null);
                    helper.assertTrue(step[0] != null && events.get(step[0]).orElseThrow().type().equals(STEP_A.id),
                            "the first step did not start");
                    SpaceServer.get().restartEvents();
                    EventService again = events(helper);
                    helper.assertTrue(progress(helper, SCENARIO).event().equals(Optional.of(step[0])),
                            "the restart lost the step");
                    again.end(step[0]);
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    ScenarioProgress second = progress(helper, SCENARIO);
                    helper.assertTrue(second.step() == 1 && second.event().isEmpty(), "" + second);
                    advance(60);
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, STEP_B).isEmpty(), "started although its condition is false");
                    secondStepAllowed = true;
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, STEP_B).size() == 1, "the second step did not start");
                    stopAll(helper, STEP_B);
                })
                .thenIdle(25)
                .thenExecute(() -> helper.assertTrue(events(helper).scenarios().stream()
                        .noneMatch(p -> p.scenario().equals(SCENARIO)), "a finished scenario stays"))
                .thenSucceed();
    }

    /** Une étape refusée, par une condition du type ou par un mod, n'est pas retentée à chaque tour des événements. */
    @GameTest(template = "empty", batch = "eventretry", timeoutTicks = 900)
    public static void aRefusedScenarioStepWaitsBeforeItsNextTry(GameTestHelper helper) {
        Settings.reset();
        EventService events = events(helper);
        STEP_A.reset();
        STEP_B.reset();
        events.stopScenario(SCENARIO);
        STEP_A.can = false;
        long skipped = events.skippedByCondition(STEP_A.id);
        int[] cancelled = new int[1];
        long[] tried = new long[2];
        Consumer<SpaceEventStartEvent> cancel = e -> {
            if (e.spaceEvent().type().equals(STEP_A.id)) {
                cancelled[0]++;
                e.setCanceled(true);
            }
        };
        events.startScenario(SCENARIO);
        helper.startSequence()
                .thenIdle(205)
                .thenExecute(() -> {
                    tried[0] = events.skippedByCondition(STEP_A.id) - skipped;
                    events.stopScenario(SCENARIO);
                    STEP_A.can = true;
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, SpaceEventStartEvent.class,
                            cancel);
                    events.startScenario(SCENARIO);
                })
                .thenIdle(205)
                .thenExecute(() -> {
                    events.stopScenario(SCENARIO);
                    tried[1] = cancelled[0];
                    cancelled[0] = 0;
                    // Avec une attente courte, elle est bien retentée.
                    Settings.hold(SpaceConfig.EVENT_SCENARIO_RETRY, 2);
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenExecute(() -> events.startScenario(SCENARIO))
                .thenIdle(105)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(cancel);
                    events.stopScenario(SCENARIO);
                    STEP_A.reset();
                    Settings.reset();
                    helper.assertTrue(tried[0] == 1 && tried[1] == 1 && cancelled[0] >= 2 && cancelled[0] <= 4,
                            "in ten seconds a refused step was tried " + tried[0] + " times, a cancelled one " + tried[1]
                                    + " times; with a wait of 2 s, " + cancelled[0] + " times in five seconds");
                })
                .thenSucceed();
    }

    /** Une étape dont le type ou la condition lève n'est pas retentée (ni signalée) à chaque tour des événements. */
    @GameTest(template = "empty", batch = "eventbrokenstep", timeoutTicks = 600)
    public static void aScenarioStepThatThrowsWaitsBeforeItsNextTry(GameTestHelper helper) {
        Settings.reset();
        EventService events = events(helper);
        STEP_A.reset();
        STEP_B.reset();
        events.stopScenario(SCENARIO);
        events.stopScenario(BROKEN_SCENARIO);
        STEP_A.placeThrows = true;
        brokenConditionTries = 0;
        events.startScenario(SCENARIO);
        events.startScenario(BROKEN_SCENARIO);
        helper.startSequence()
                .thenIdle(105)
                .thenExecute(() -> {
                    int places = STEP_A.places;
                    int conditions = brokenConditionTries;
                    events.stopScenario(SCENARIO);
                    events.stopScenario(BROKEN_SCENARIO);
                    STEP_A.reset();
                    STEP_B.reset();
                    helper.assertTrue(places == 1 && conditions == 1, "in five seconds a throwing type was tried "
                            + places + " times, a throwing condition " + conditions + " times");
                })
                .thenSucceed();
    }

    private static ScenarioProgress progress(GameTestHelper helper, Id scenario) {
        return events(helper).scenarios().stream().filter(p -> p.scenario().equals(scenario)).findFirst()
                .orElseThrow(() -> new net.minecraft.gametest.framework.GameTestAssertException(
                        "scenario " + scenario + " is not running"));
    }

    @GameTest(template = "empty", batch = "eventpack", timeoutTicks = 300)
    public static void aScenarioFromADataPackIsLoaded(GameTestHelper helper) {
        EventService events = events(helper);
        STEP_A.reset();
        STEP_B.reset();
        STEP_B.duration = 0;
        events.stopScenario(PACK);
        Id file = new Id("essai", "faux");
        for (String bad : List.of("{\"format\":2,\"steps\":[{\"type\":\"a:b\"}]}", "{\"format\":1,\"steps\":[]}",
                "{\"format\":1,\"steps\":[{\"type\":\"a:b\",\"after\":1}]}",
                "{\"format\":1,\"steps\":[{\"type\":\"a:b\",\"condition\":{\"moon_is_full\":1}}]}")) {
            ScenarioLoader.Read read = ScenarioLoader.read(Map.of(file, bad));
            helper.assertTrue(read.scenarios().isEmpty() && read.problems().size() == 1, "accepted: " + bad);
        }
        helper.assertTrue(events.startScenario(PACK).steps() == 2, "the file was not read");
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, STEP_A).size() == 1, "the first step did not start");
                    stopAll(helper, STEP_A);
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    // La seconde étape ne dure rien : elle part et le scénario se termine.
                    helper.assertTrue(STEP_B.ends.size() == 1, "the second step did not happen");
                    helper.assertTrue(events.scenarios().stream().noneMatch(p -> p.scenario().equals(PACK)),
                            "a finished scenario stays");
                    STEP_B.reset();
                })
                .thenSucceed();
    }

    private static Anchor around(String body) {
        return new Anchor(Ref.body(Id.parse(body)), Motion.still());
    }

    private static CompoundTag named(String name) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        return tag;
    }

    private static SpaceEvent named(GameTestHelper helper, Probe type, String name) {
        return everything(helper, type).stream().filter(e -> e.data().getString("name").equals(name)).findFirst()
                .orElseThrow(() -> new net.minecraft.gametest.framework.GameTestAssertException(
                        "no " + type.id + " for " + name));
    }

    @GameTest(template = "empty", batch = "eventruns", timeoutTicks = 400)
    public static void aScenarioRunsSeveralTimesAtOnce(GameTestHelper helper) {
        EventService events = events(helper);
        RUN_A.reset();
        events.stopScenario(TWICE);
        helper.assertTrue(events.startScenario(TWICE, ScenarioStart.named("north").at(around("eriniumspace:sun"))
                .with(named("north"))).instance().equals("north"), "the run is not named");
        events.startScenario(TWICE, ScenarioStart.named("south").with(named("south")));
        events.startScenario(TWICE, ScenarioStart.named("east").with(named("east")));
        helper.assertTrue(refusal(() -> events.startScenario(TWICE, ScenarioStart.named("north"))).equals("in_use"),
                "the same run started twice");
        helper.assertTrue(events.stopScenario(TWICE, "east"), "the third run was not stopped");
        helper.assertTrue(!events.stopScenario(TWICE, "east"), "stopped twice");
        SpaceServer.get().restartEvents();
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> {
                    EventService again = events(helper);
                    helper.assertTrue(running(helper, RUN_A).size() == 2, "running: " + running(helper, RUN_A).size());
                    helper.assertTrue(named(helper, RUN_A, "north").anchor().orElseThrow()
                            .equals(named(helper, RUN_A, "north").anchor().orElseThrow()), "no place");
                    helper.assertTrue(named(helper, RUN_A, "north").anchor().orElseThrow().around().key()
                            .equals("eriniumspace:sun"), "the place of the run is not taken");
                    helper.assertTrue(named(helper, RUN_A, "south").anchor().orElseThrow().around().key()
                            .equals("eriniumspace:home"), "the place of the type is not taken");
                    helper.assertTrue(again.scenarios().stream().filter(p -> p.scenario().equals(TWICE)).count() == 2,
                            "runs: " + again.scenarios());
                    helper.assertTrue(again.stopScenario(TWICE), "not stopped");
                    helper.assertTrue(again.scenarios().stream().noneMatch(p -> p.scenario().equals(TWICE)),
                            "a run stays");
                    stopAll(helper, RUN_A);
                    RUN_A.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventkeep", timeoutTicks = 400)
    public static void aScenarioStepMayKeepThePlaceAndTheData(GameTestHelper helper) {
        EventService events = events(helper);
        RUN_A.reset();
        RUN_B.reset();
        RUN_A.home = "eriniumspace:sun";
        events.stopScenario(KEEPING);
        events.startScenario(KEEPING);
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> {
                    SpaceEvent first = running(helper, RUN_A).get(0);
                    events.setData(first.id(), named("kept"));
                    events.end(first.id());
                    SpaceServer.get().restartEvents();
                })
                .thenIdle(45)
                .thenExecute(() -> {
                    EventService again = events(helper);
                    SpaceEvent second = running(helper, RUN_B).get(0);
                    helper.assertTrue(second.data().getString("name").equals("kept"), "data: " + second.data());
                    helper.assertTrue(second.anchor().orElseThrow().around().key().equals("eriniumspace:sun"),
                            "place: " + second.anchor());
                    again.stopScenario(KEEPING);
                    stopAll(helper, RUN_B);
                    RUN_A.reset();
                    RUN_B.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventlink", timeoutTicks = 400)
    public static void aChainHandsOverThePlaceAndTheData(GameTestHelper helper) {
        EventService events = events(helper);
        LINK_A.reset();
        LINK_B.reset();
        LINK_A.chains = List.of(new EventChain(LINK_B.id, 0).at(around("eriniumspace:sun")).with(named("chained")));
        events.end(events.start(LINK_A.id).id());
        SpaceServer.get().restartEvents();
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> {
                    SpaceEvent next = running(helper, LINK_B).get(0);
                    helper.assertTrue(next.data().getString("name").equals("chained"), "data: " + next.data());
                    helper.assertTrue(next.anchor().orElseThrow().around().key().equals("eriniumspace:sun"),
                            "place: " + next.anchor());
                    stopAll(helper, LINK_B);
                    LINK_A.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventprolong", timeoutTicks = 400)
    public static void anEventCanBeProlongedOrCutShort(GameTestHelper helper) {
        EventService events = events(helper);
        LONG.reset();
        SpaceEvent[] event = new SpaceEvent[1];
        helper.startSequence()
                .thenExecute(() -> {
                    event[0] = events.request(LONG.id).duration(2).start();
                    SpaceEvent longer = events.setEnd(event[0].id(), now() + 1_000);
                    helper.assertTrue(longer.end() > event[0].end() + 900, "not prolonged: " + longer.end());
                    for (Runnable bad : new Runnable[] {() -> events.setEnd(event[0].id(), longer.start() - 1),
                            () -> events.setEnd(event[0].id(), Double.NaN),
                            () -> events.setEnd(UUID.randomUUID(), now() + 5)}) {
                        try {
                            bad.run();
                            helper.fail("a bad end was taken");
                        } catch (IllegalArgumentException expected) {
                            // Refusé.
                        }
                    }
                    SpaceServer.get().restartEvents();
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, LONG).size() == 1, "it ended at its first end");
                    events(helper).setEnd(event[0].id(), now());
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, LONG).isEmpty(), "it did not end");
                    LONG.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventticks", timeoutTicks = 400)
    public static void theCheckCadenceIsASetting(GameTestHelper helper) {
        EventService events = events(helper);
        LINK_A.reset();
        LINK_B.reset();
        Settings.reset();
        Settings.hold(SpaceConfig.EVENT_CHECK_TICKS, 72_000);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    LINK_A.chains = List.of(new EventChain(LINK_B.id, 0));
                    events.end(events.start(LINK_A.id).id());
                })
                .thenIdle(45)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, LINK_B).isEmpty(), "checked every second");
                    Settings.hold(SpaceConfig.EVENT_CHECK_TICKS, 1);
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(running(helper, LINK_B).size() == 1, "not checked at every tick");
                    stopAll(helper, LINK_B);
                    Settings.reset();
                    LINK_A.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventpackconditions")
    public static void aModAddsConditionsToDataPacks(GameTestHelper helper) {
        Id file = new Id("essai", "faux");
        ScenarioLoader.Read read = ScenarioLoader.read(Map.of(file, "{\"format\":1,\"steps\":["
                + "{\"type\":\"a:b\",\"condition\":{\"eriniumspace:test_flag\":false}},"
                + "{\"type\":\"a:b\",\"keep_place\":true,\"keep_data\":true,\"condition\":"
                + "{\"solar_activity_at_least\":{\"star\":\"eriniumspace:sun\",\"activity\":0}}}]}"));
        helper.assertTrue(read.problems().isEmpty(), read.problems().toString());
        List<Scenario.Step> steps = read.scenarios().get(file).steps();
        helper.assertTrue(!steps.get(0).condition().test(null) && !steps.get(0).keepPlace(), "the first step");
        helper.assertTrue(steps.get(1).keepPlace() && steps.get(1).keepData(), "the second step keeps nothing");
        helper.assertTrue(ScenarioLoader.read(Map.of(file, "{\"format\":1,\"steps\":[{\"type\":\"a:b\","
                + "\"condition\":{\"nobody:knows\":1}}]}")).problems().size() == 1, "an unknown condition");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eventbatch")
    public static void aBatchAbandonedRestoresTheScenarios(GameTestHelper helper) {
        SpaceService space = space(helper);
        EventService events = events(helper);
        events.stopScenario(SCENARIO);
        events.stopScenario(PACK);
        events.startScenario(PACK);
        FIRST.reset();
        FIRST.chains = List.of(new EventChain(SECOND.id, 100_000));
        UUID first = events.start(FIRST.id).id();
        int waiting = SpaceServer.get().pendingEventChains();
        double lastEnd = events.lastEnd(FIRST.id).orElse(-1);
        try {
            space.storage().batch(Durability.IMMEDIATE, batch -> {
                events.startScenario(SCENARIO);
                events.stopScenario(PACK);
                events.end(first);
                throw new IllegalStateException("abandoned on purpose");
            });
            helper.fail("the batch went through");
        } catch (IllegalStateException e) {
            // Voulu.
        }
        Set<Id> runs = events.scenarios().stream().map(ScenarioProgress::scenario).collect(Collectors.toSet());
        helper.assertTrue(runs.contains(PACK) && !runs.contains(SCENARIO), "scenarios after the batch: " + runs);
        helper.assertTrue(events.get(first).orElseThrow().state() == SpaceEvent.State.ACTIVE, "the end stayed");
        helper.assertTrue(SpaceServer.get().pendingEventChains() == waiting, "the chain stayed");
        helper.assertTrue(events.lastEnd(FIRST.id).orElse(-1) == lastEnd, "the last end stayed");
        FIRST.reset();
        events.end(first);
        events.stopScenario(PACK);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eventcatchup", timeoutTicks = 300)
    public static void catchUpIsPerType(GameTestHelper helper) {
        longStop(helper, 5, Map.of(CATCH, 2, PLENTY, 5));
    }

    @GameTest(template = "empty", batch = "eventlongstop", timeoutTicks = 300)
    public static void aLongStopDoesNotFireADozenEvents(GameTestHelper helper) {
        longStop(helper, 20, Map.of(PLENTY, 20));
    }

    /** Arrêt de cinquante périodes et plus : on compte ce qui est reconstitué de ce temps et ce qui est annoncé. */
    private static void longStop(GameTestHelper helper, int setting, Map<Probe, Integer> expected) {
        Settings.reset();
        expected.keySet().forEach(Probe::reset);
        Settings.hold(SpaceConfig.EVENT_CATCH_UP, setting);
        Map<Probe, Set<UUID>> before = new java.util.HashMap<>();
        Map<Id, Integer> announced = new java.util.HashMap<>();
        Consumer<SpaceEventStartEvent> starts = e -> announced.merge(e.spaceEvent().type(), 1, Integer::sum);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "setting"))
                .thenIdle(2)
                .thenExecute(() -> {
                    SpaceServer.get().restartEvents();
                    expected.keySet().forEach(type -> {
                        type.interval = 10;
                        // Seule la dernière occurrence reconstituée court encore au retour.
                        type.duration = 5;
                    });
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    expected.keySet().forEach(type -> before.put(type, everything(helper, type).stream()
                            .map(SpaceEvent::id).collect(Collectors.toSet())));
                    // Juste après un multiple de la période : aucune autre ne tombe pendant qu'on regarde.
                    advance((Math.floor(now() / 10) + 50) * 10 + 0.5 - now());
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, SpaceEventStartEvent.class,
                            starts);
                    SpaceServer.get().restartEvents();
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(starts);
                    expected.forEach((type, count) -> {
                        long rebuilt = everything(helper, type).stream()
                                .filter(e -> !before.get(type).contains(e.id())).count();
                        helper.assertTrue(rebuilt == count, type.id + " rebuilt " + rebuilt + ", not " + count);
                        helper.assertTrue(announced.getOrDefault(type.id, 0) == 1,
                                type.id + " announced " + announced.get(type.id) + " times at once");
                    });
                    expected.keySet().forEach(Probe::reset);
                    Settings.release(SpaceConfig.EVENT_CATCH_UP);
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "setting"))
                .thenExecute(() -> SpaceServer.get().restartEvents())
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eventdates")
    public static void realDatesSurviveInTheHistory(GameTestHelper helper) {
        EventService events = events(helper);
        WAIT.reset();
        Instant before = Instant.now().minusSeconds(1);
        UUID id = events.start(WAIT.id).id();
        helper.assertTrue(events.get(id).orElseThrow().endedAt().isEmpty(), "an end date before the end");
        events.end(id);
        SpaceEvent ended = events.get(id).orElseThrow();
        helper.assertTrue(ended.startedAt().orElse(Instant.EPOCH).isAfter(before)
                && ended.endedAt().orElse(Instant.EPOCH).isAfter(before), "no real dates: " + ended.startedAt());
        SpaceServer.get().restartEvents();
        SpaceEvent kept = events(helper).history().stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
        helper.assertTrue(kept != null && kept.startedAt().equals(ended.startedAt())
                && kept.endedAt().equals(ended.endedAt()), "the dates did not survive");
        helper.assertTrue(events(helper).lastEnd(WAIT.id).isPresent(), "no last end");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eventcommon")
    public static void theCommonConditionsReadTheWorld(GameTestHelper helper) {
        EventService events = events(helper);
        Id home = new Id(EriniumSpace.ID, "home");
        Id nowhere = new Id(EriniumSpace.ID, "nowhere");
        for (Map.Entry<String, EventCondition> yes : Map.of(
                "bodyExists", EventConditions.bodyExists(home),
                "environmentAt", EventConditions.environmentAt(environment -> environment != null),
                "playersOnline", EventConditions.playersOnline(0),
                "notWhileActive", EventConditions.notWhileActive(AFTER.id)).entrySet()) {
            AFTER.reset();
            AFTER.wanted = List.of(yes.getValue());
            helper.assertTrue(refusal(() -> events.end(events.start(AFTER.id).id())).isEmpty(),
                    yes.getKey() + " refused");
        }
        for (Map.Entry<String, EventCondition> no : Map.of(
                "bodyExists", EventConditions.bodyExists(nowhere),
                "environmentAt", EventConditions.environmentAt(environment -> false),
                "playersOnline", EventConditions.playersOnline(10_000),
                "inDimension", EventConditions.inDimension(nowhere),
                "afterEvent", EventConditions.afterEvent(nowhere, 0),
                "afterEvent too soon", EventConditions.afterEvent(AFTER.id, 100_000)).entrySet()) {
            AFTER.reset();
            AFTER.wanted = List.of(no.getValue());
            helper.assertTrue(refusal(() -> events.start(AFTER.id)).equals("condition"), no.getKey() + " accepted");
        }
        AFTER.reset();
        AFTER.wanted = List.of(EventConditions.afterEvent(AFTER.id, 0));
        events.end(events.start(AFTER.id).id());
        AFTER.reset();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eventclient")
    public static void aClientCannotStartAnEvent(GameTestHelper helper) {
        EventService events = events(helper);
        WAIT.reset();
        events.stopScenario(PACK);
        ZoneGameTests.Ear ear = new ZoneGameTests.Ear(helper, helper.absolutePos(BlockPos.ZERO));
        ear.ask(0, "space event start " + WAIT.id);
        ear.ask(0, "space scenario start " + PACK);
        helper.assertTrue(running(helper, WAIT).isEmpty()
                && events.scenarios().stream().noneMatch(p -> p.scenario().equals(PACK)),
                "a player without the right started something");
        String said = ear.ask(2, "space event start " + WAIT.id);
        helper.assertTrue(running(helper, WAIT).size() == 1, "the operator could not: " + said);
        WAIT.wanted = List.of(context -> false);
        said = ear.ask(2, "space event start " + WAIT.id);
        helper.assertTrue(said.contains("condition"), "the refusal is not said: " + said);
        said = ear.ask(2, "space scenario start " + PACK);
        helper.assertTrue(events.scenarios().stream().anyMatch(p -> p.scenario().equals(PACK)), "no scenario: " + said);
        said = ear.ask(2, "space scenario list");
        helper.assertTrue(said.contains(PACK.toString()), "not listed: " + said);
        ear.ask(2, "space scenario stop " + PACK);
        helper.assertTrue(events.scenarios().stream().noneMatch(p -> p.scenario().equals(PACK)), "not stopped");
        WAIT.reset();
        stopAll(helper, WAIT);
        helper.succeed();
    }
}
