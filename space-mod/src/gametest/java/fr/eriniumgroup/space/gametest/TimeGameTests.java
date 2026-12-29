package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.SpaceEventStartEvent;
import fr.eriniumgroup.space.api.event.UniverseTimeSetEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** L'heure de l'univers se pose et saute : les trajets arrivent, les événements sautés se taisent. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class TimeGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id MOON = new Id(EriniumSpace.ID, "moon");

    private TimeGameTests() {
    }

    private static Runnable guard(Runnable step) {
        return () -> {
            try {
                step.run();
            } catch (GameTestAssertException e) {
                throw e;
            } catch (RuntimeException | AssertionError e) {
                throw new GameTestAssertException(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        };
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }

    /** Seul dans son lot : l'heure est celle de tout le serveur. Elle est remise à la fin. */
    @GameTest(template = "empty", batch = "universe_time", timeoutTicks = 400)
    public static void theTimeOfTheUniverseCanBeSetForwardAndBack(GameTestHelper helper) {
        SpaceService service = SpaceApi.require(helper.getLevel().getServer());
        List<UniverseTimeSetEvent> heard = new ArrayList<>();
        List<UUID> started = new ArrayList<>();
        Consumer<UniverseTimeSetEvent> listener = heard::add;
        Consumer<SpaceEventStartEvent> starts = event -> started.add(event.spaceEvent().id());
        double[] before = new double[2];
        Vessel[] ship = new Vessel[1];
        SpaceEvent[] later = new SpaceEvent[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, UniverseTimeSetEvent.class, listener);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, SpaceEventStartEvent.class, starts);
                    ship[0] = service.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
                    service.vessels().travel(ship[0].id(), Destination.orbit(MOON));
                }))
                .thenWaitUntil(guard(() -> check(service.vessels().get(ship[0].id()).orElseThrow().state()
                        instanceof VesselState.Travelling, "the ship did not leave")))
                .thenExecute(guard(() -> {
                    VesselState.Travelling leg = (VesselState.Travelling) service.vessels().get(ship[0].id()).orElseThrow()
                            .state();
                    before[0] = service.time();
                    before[1] = System.nanoTime();
                    check(leg.arrival() > before[0] + 5, "a trip too short to show anything: " + (leg.arrival() - before[0]));
                    later[0] = service.events().request(EventGameTests.STORM).startAt(before[0] + 50_000).duration(10).start();
                    double to = Math.max(leg.arrival(), before[0] + 50_000) + 100;
                    service.setTime(to);
                    check(Math.abs(service.time() - to) < 5, "the time is " + service.time() + ", not " + to);
                    check(heard.size() == 1 && Math.abs(heard.get(0).after() - to) < 1e-6
                            && Math.abs(heard.get(0).before() - before[0]) < 5, "heard " + heard.size() + " event(s)");
                }))
                .thenWaitUntil(guard(() -> {
                    check(!(service.vessels().get(ship[0].id()).orElseThrow().state() instanceof VesselState.Travelling),
                            "the ship has not arrived");
                    check(service.events().get(later[0].id()).orElseThrow().state() == SpaceEvent.State.ENDED,
                            "the event skipped over is not over");
                }))
                .thenExecute(guard(() -> {
                    check(!started.contains(later[0].id()), "an event nobody lived through was announced");
                    double back = before[0] + (System.nanoTime() - before[1]) / 1e9 * service.timeRate();
                    service.setTime(back);
                    check(Math.abs(service.time() - back) < 5, "time did not go back: " + service.time());
                    for (double wrong : new double[] {Double.NaN, Double.POSITIVE_INFINITY}) {
                        try {
                            service.setTime(wrong);
                            throw new GameTestAssertException("accepted " + wrong);
                        } catch (IllegalArgumentException expected) {
                            // refusé
                        }
                    }
                    double now = service.time();
                    helper.getLevel().getServer().getCommands().performPrefixedCommand(
                            helper.getLevel().getServer().createCommandSourceStack(), "space time add 1000");
                    check(service.time() - now > 999 && service.time() - now < 1005, "the command moved " + (service.time() - now));
                    helper.getLevel().getServer().getCommands().performPrefixedCommand(
                            helper.getLevel().getServer().createCommandSourceStack(), "space time set " + (long) now);
                    check(Math.abs(service.time() - now) < 5, "the command set " + service.time());
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    MinecraftForge.EVENT_BUS.unregister(starts);
                    service.vessels().remove(ship[0].id());
                }))
                .thenSucceed();
    }
}
