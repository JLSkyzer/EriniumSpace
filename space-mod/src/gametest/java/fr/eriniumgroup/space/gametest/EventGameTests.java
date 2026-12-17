package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.SpaceEventEndEvent;
import fr.eriniumgroup.space.api.event.SpaceEventStartEvent;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.EventService;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.time.UniverseClock;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les événements d'un mod, par la seule API. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class EventGameTests {
    /** Ne se déclenche que sur demande. */
    static final Id STORM = new Id(EriniumSpace.ID, "test_storm");
    /** Se déclenche seul toutes les quarante secondes d'univers. */
    static final Id PULSE = new Id(EriniumSpace.ID, "test_pulse");
    /** Comme le précédent, mais un fichier de data pack le coupe. */
    static final Id QUIET = new Id(EriniumSpace.ID, "test_quiet");

    static SpaceEventType type(Id id, double interval) {
        return new SpaceEventType() {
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
                return 100;
            }

            @Override
            public Optional<Anchor> place(EventContext context) {
                return Optional.of(new Anchor(Ref.body(Id.parse("eriniumspace:home")), Motion.still()));
            }

            @Override
            public CompoundTag data(EventContext context) {
                CompoundTag data = new CompoundTag();
                data.putInt("Strength", 3);
                return data;
            }
        };
    }

    private static <T extends Event> Consumer<T> listen(Class<T> type, Consumer<T> listener) {
        Consumer<T> registered = listener::accept;
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, registered);
        return registered;
    }

    private static EventService events(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer()).events();
    }

    private static long storms(EventService events) {
        return events.active().stream().filter(e -> e.type().equals(STORM)).count();
    }

    @GameTest(template = "empty", batch = "events")
    public static void aModStartsCancelsAndEndsEvents(GameTestHelper helper) {
        EventService events = events(helper);
        List<UUID> started = new ArrayList<>();
        List<UUID> ended = new ArrayList<>();
        Consumer<SpaceEventStartEvent> starts = listen(SpaceEventStartEvent.class, e -> {
            if (e.spaceEvent().data().getBoolean("Refuse")) {
                e.setCanceled(true);
            } else {
                started.add(e.spaceEvent().id());
            }
        });
        Consumer<SpaceEventEndEvent> ends = listen(SpaceEventEndEvent.class, e -> ended.add(e.spaceEvent().id()));

        SpaceEvent storm = events.start(STORM);
        helper.assertTrue(storm.state() == SpaceEvent.State.ACTIVE && started.contains(storm.id()), "not started");
        helper.assertTrue(storm.data().getInt("Strength") == 3 && storm.anchor().isPresent(),
                "the type's place and data are missing");
        // La fin est « début + 100 » : la différence ne retombe pas toujours au bit près sur 100.
        helper.assertTrue(Math.abs(storm.end() - storm.start() - 100) < 1e-6,
                "wrong duration: " + (storm.end() - storm.start()));

        CompoundTag refuse = new CompoundTag();
        refuse.putBoolean("Refuse", true);
        long before = storms(events);
        String reason = "";
        try {
            events.request(STORM).data(refuse).start();
        } catch (SpaceRefusedException e) {
            reason = e.reason().path();
        }
        helper.assertTrue(reason.equals("cancelled") && storms(events) == before, "a cancelled start left something");

        CompoundTag changed = new CompoundTag();
        changed.putString("Note", "seen");
        helper.assertTrue(events.setData(storm.id(), changed).data().getString("Note").equals("seen"), "data kept");

        helper.assertTrue(events.end(storm.id()) && ended.contains(storm.id()), "not ended");
        helper.assertTrue(events.get(storm.id()).orElseThrow().state() == SpaceEvent.State.ENDED, "still running");
        helper.assertTrue(events.history().stream().anyMatch(e -> e.id().equals(storm.id())), "not in history");
        helper.assertTrue(!events.end(storm.id()), "ended twice");

        double now = SpaceServer.get().simulation().clock().time();
        SpaceEvent later = events.request(STORM).startAt(now + 100_000).duration(Double.POSITIVE_INFINITY).start();
        helper.assertTrue(later.state() == SpaceEvent.State.SCHEDULED
                && events.scheduled().stream().anyMatch(e -> e.id().equals(later.id())), "not scheduled");
        helper.assertTrue(events.end(later.id()) && events.get(later.id()).isEmpty()
                && !started.contains(later.id()) && !ended.contains(later.id()), "a cancelled plan made noise");

        MinecraftForge.EVENT_BUS.unregister(starts);
        MinecraftForge.EVENT_BUS.unregister(ends);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "events", timeoutTicks = 200)
    public static void aDataPackWinsOverTheCode(GameTestHelper helper) {
        // Un premier tour pose les repères, puis l'heure passe plusieurs périodes d'un coup.
        helper.runAfterDelay(25, () -> {
            UniverseClock clock = SpaceServer.get().simulation().clock();
            clock.advance(200 / Math.max(clock.rate(), 1e-9));
            helper.runAfterDelay(25, () -> {
                EventService events = events(helper);
                List<Id> happened = Stream.concat(events.active().stream(), events.history().stream())
                        .map(SpaceEvent::type).toList();
                helper.assertTrue(happened.contains(PULSE), "the type from code never happened");
                helper.assertTrue(!happened.contains(QUIET), "the file did not switch the type off");
                helper.succeed();
            });
        });
    }
}
