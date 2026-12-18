package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.EnergyStore;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.AtmosphereEntryEvent;
import fr.eriniumgroup.space.api.event.AtmosphereExitEvent;
import fr.eriniumgroup.space.api.event.LandingEvent;
import fr.eriniumgroup.space.api.event.TakeoffEvent;
import fr.eriniumgroup.space.api.event.VesselArriveEvent;
import fr.eriniumgroup.space.api.event.VesselUndockEvent;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les passages d'un monde à l'espace et retour : l'engin, son équipage et son état partent ensemble, ou rien ne part.
 * Les engins sont posés sur le monde des essais, qui est la surface de Terra.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class PassageGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    private static final Id MOON = Id.parse("eriniumspace:moon");
    private static final Id OVERWORLD = Id.parse("minecraft:overworld");
    private static final Id ZONE = Id.parse("eriniumspace:test_zone");

    @GameTest(template = "empty", batch = "passageExit", timeoutTicks = 800)
    public static void climbingOutArrivesFlyingWithTheSameCrewAndState(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 0);
        ServerPlayer[] pilot = new ServerPlayer[1];
        ArmorStand[] standing = new ArmorStand[1];
        List<String> before = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    pilot[0] = trip.pilot(GameType.SURVIVAL);
                    Assembly craft = trip.assembly();
                    craft.customData().put("eriniumspace_test", new byte[] {1, 2, 3});
                    craft.variables().setBoolean("sport", true);
                    for (EnergyStore store : craft.energy().stores()) {
                        store.set(store.capacity() * 0.4);
                    }
                    craft.energy().setBattery(craft.energy().batteryCapacity() * 0.3);
                    standing[0] = trip.standing();
                })
                .thenWaitUntil(() -> helper.assertTrue(trip.body().carried().contains(standing[0]), "not carried"))
                // Les sièges sont pris au tick qui suit : qui n'est pas encore assis ne part pas avec l'engin.
                .thenWaitUntil(() -> helper.assertTrue("conducteur".equals(trip.seat(pilot[0])), "pilot not seated"))
                .thenExecute(() -> {
                    before.addAll(Trip.contents(trip.assembly()));
                    trip.climbOut();
                })
                .thenWaitUntil(() -> trip.expectFlying())
                .thenWaitUntil(() -> helper.assertTrue(pilot[0].level() == trip.zone
                        && "conducteur".equals(trip.seat(pilot[0])), "the pilot is in "
                        + pilot[0].level().dimension().location() + " on " + trip.seat(pilot[0])))
                .thenIdle(5)
                .thenExecute(() -> {
                    Assembly craft = trip.assembly();
                    helper.assertTrue(craft.id().equals(trip.key), "another craft: " + craft.id());
                    helper.assertTrue(trip.copies() == 1, trip.copies() + " craft for this vessel");
                    helper.assertTrue(Trip.contents(craft).equals(before), before + " became " + Trip.contents(craft));
                    Entity stand = trip.zone.getEntity(standing[0].getUUID());
                    Vec3d at = trip.body().location().position();
                    helper.assertTrue(stand != null && stand.position().distanceTo(new Vec3(at.x(), at.y(), at.z())) < 8,
                            "the one standing on it was left: " + stand);
                    helper.assertTrue(trip.vessels.get(trip.id).orElseThrow().crew().size() == 1, "crew lost");
                    trip.close();
                })
                .thenSucceed();
    }

    /** Une créature assise passe avec l'engin, sur le même siège. */
    @GameTest(template = "empty", batch = "passageCrew", timeoutTicks = 800)
    public static void aMobSeatedAboardPassesWithTheCraft(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 11);
        ServerPlayer[] pilot = new ServerPlayer[1];
        Entity[] pig = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.TWO_SEATS))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    pilot[0] = trip.pilot(GameType.SURVIVAL);
                    pig[0] = trip.pig();
                })
                .thenWaitUntil(() -> helper.assertTrue("passager".equals(trip.seat(pig[0]))
                        && "conducteur".equals(trip.seat(pilot[0])), "not seated yet: " + trip.seat(pig[0])))
                .thenExecute(trip::climbOut)
                .thenWaitUntil(() -> trip.expectFlying())
                .thenWaitUntil(() -> {
                    Entity moved = trip.zone.getEntity(pig[0].getUUID());
                    helper.assertTrue(moved != null && "passager".equals(trip.seat(moved)), "the pig stayed: "
                            + (moved == null ? "it is not in the zone, found in " + trip.whereIs(pig[0])
                            : "in the zone, on " + trip.seat(moved)));
                })
                .thenExecute(() -> {
                    helper.assertTrue(trip.vessels.get(trip.id).orElseThrow().crew().size() == 2, "crew lost");
                    trip.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "passageEntry", timeoutTicks = 800)
    public static void enteringArrivesAtTheEntryHeight(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 1);
        ServerPlayer[] pilot = new ServerPlayer[1];
        double[] arrived = new double[2];
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.vessel(TestDeclarations.CRAFT))
                .thenExecute(() -> trip.vessels.fly(trip.id, Ref.body(HOME), new Vec3d(0, 25_000, 0)))
                .thenWaitUntil(trip::flyingWithBody)
                .thenExecute(() -> pilot[0] = trip.pilot(GameType.SURVIVAL))
                .thenIdle(10)
                // Sous 1,2 rayon de Terra (10 000 m) : il entre.
                .thenExecute(() -> trip.vessels.fly(trip.id, Ref.body(HOME), new Vec3d(0, 11_000, 0)))
                .thenWaitUntil(() -> {
                    trip.expectLanded();
                    arrived[0] = trip.body().location().position().y();
                    arrived[1] = trip.body().velocity().y();
                })
                .thenWaitUntil(() -> helper.assertTrue(pilot[0].level() == trip.site.level
                        && "conducteur".equals(trip.seat(pilot[0])), "the pilot is in "
                        + pilot[0].level().dimension().location() + " on " + trip.seat(pilot[0])))
                .thenExecute(() -> {
                    helper.assertTrue(arrived[0] > 90 && arrived[0] <= 101, "arrived at y " + arrived[0]);
                    helper.assertTrue(arrived[1] >= -21, "falling at " + arrived[1]);
                    helper.assertTrue(trip.copies() == 1, trip.copies() + " craft for this vessel");
                    trip.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "passageBounce", timeoutTicks = 800)
    public static void noBounceBetweenExitAndEntry(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 2);
        int[] passages = new int[2];
        Consumer<Event> count = event -> {
            if (event instanceof AtmosphereExitEvent exit && exit.vessel().map(v -> v.id().equals(trip.id))
                    .orElse(false)) {
                passages[0]++;
            }
            if (event instanceof AtmosphereEntryEvent entry && entry.vessel().map(v -> v.id().equals(trip.id))
                    .orElse(false)) {
                passages[1]++;
            }
        };
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    trip.pilot(GameType.SURVIVAL);
                    listen(AtmosphereExitEvent.class, count);
                    listen(AtmosphereEntryEvent.class, count);
                    trip.climbOut();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenIdle(200)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(count);
                    helper.assertTrue(passages[0] == 1 && passages[1] == 0,
                            passages[0] + " exits, " + passages[1] + " entries");
                    trip.expectFlying();
                    trip.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "passageRefused", timeoutTicks = 800)
    public static void aRefusedWorldChangeLeavesEverythingWhereItWas(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 3);
        ServerPlayer[] pilot = new ServerPlayer[1];
        int[] refused = new int[1];
        Consumer<EntityTravelToDimensionEvent> refuse = event -> {
            if (event.getEntity().getType().toShortString().equals("assembly")) {
                refused[0]++;
                event.setCanceled(true);
            }
        };
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    pilot[0] = trip.pilot(GameType.SURVIVAL);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false,
                            EntityTravelToDimensionEvent.class, refuse);
                    trip.climbOut();
                })
                .thenWaitUntil(() -> helper.assertTrue(refused[0] > 0, "no passage tried yet"))
                .thenIdle(20)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(refuse);
                    trip.expectLanded();
                    helper.assertTrue(trip.body().location().dimension().equals(OVERWORLD), "the craft left");
                    helper.assertTrue(pilot[0].level() == trip.site.level && "conducteur".equals(trip.seat(pilot[0])),
                            "the pilot is in " + pilot[0].level().dimension().location() + " on "
                                    + trip.seat(pilot[0]));
                    helper.assertTrue(trip.copies() == 1, trip.copies() + " craft for this vessel");
                    helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty(), "the note stayed");
                    trip.close();
                })
                .thenSucceed();
    }

    /** Arrêté entre la note et la copie, ou après la copie : la note est résolue par l'endroit où est l'engin. */
    @GameTest(template = "empty", batch = "passageInterrupted", timeoutTicks = 800)
    public static void anInterruptedPassageResolvesByWhereTheCraftIs(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 4);
        VesselState.Flying[] arrival = new VesselState.Flying[1];
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    Vec3d in = new Vec3d(5 * 16384 + 0.5, 128, 0.5);
                    trip.forceZone(in);
                    arrival[0] = new VesselState.Flying(Ref.body(HOME), new Vec3d(0, 25_000, 0),
                            fr.eriniumgroup.space.core.coordinates.Quat.IDENTITY, Vec3d.ZERO,
                            new WorldPos(ZONE, in, fr.eriniumgroup.space.core.coordinates.Quat.IDENTITY));
                    SpaceServer.get().forcePassageNote(trip.id, arrival[0]);
                    SpaceServer.get().restartPassages();
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    // La copie n'a pas eu lieu : rien ne change.
                    trip.expectLanded();
                    helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty(), "the note stayed");
                    SpaceServer.get().forcePassageNote(trip.id, arrival[0]);
                    Vec3d at = arrival[0].at().position();
                    trip.assembly().entity().teleportTo(trip.zone, at.x(), at.y(), at.z(), java.util.Set.of(), 0, 0);
                    SpaceServer.get().restartPassages();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenExecute(() -> {
                    helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty(), "the note stayed");
                    helper.assertTrue(trip.copies() == 1, trip.copies() + " craft for this vessel");
                    trip.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "passageTrip", timeoutTicks = 1200)
    public static void aTripCarriesTheBodyWithIt(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 5);
        ServerPlayer[] pilot = new ServerPlayer[1];
        Vec3d[] held = new Vec3d[1];
        int[] arrivals = new int[1];
        Consumer<VesselArriveEvent> arrive = event -> {
            if (event.vessel().id().equals(trip.id)) {
                arrivals[0]++;
            }
        };
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    pilot[0] = trip.pilot(GameType.SURVIVAL);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselArriveEvent.class, arrive);
                    trip.vessels.travel(trip.id, Destination.orbit(MOON));
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(trip.body().location().dimension().equals(ZONE), "not in the zone yet");
                    helper.assertTrue(pilot[0].level() == trip.zone && trip.seat(pilot[0]) != null, "pilot not yet");
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(trip.state() instanceof VesselState.Travelling, "state " + trip.state());
                    held[0] = trip.body().location().position();
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(trip.body().location().position().minus(held[0]).length() < 0.1,
                            "it moved during the trip");
                    trip.endTrip();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenIdle(10)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(arrive);
                    helper.assertTrue(arrivals[0] == 1, arrivals[0] + " arrivals");
                    Vec3d at = trip.space.poseOf(Ref.vessel(trip.id)).orElseThrow().position()
                            .relativeTo(trip.space.poseOf(Ref.body(MOON)).orElseThrow().position());
                    helper.assertTrue(at.length() < 20_000, "not at the moon: " + at);
                    helper.assertTrue("conducteur".equals(trip.seat(pilot[0])), "the pilot got off");
                    trip.close();
                })
                .thenSucceed();
    }

    /** Deux véhicules passent en même temps : chacun sa case, chacun son équipage. */
    @GameTest(template = "empty", batch = "passageTwo", timeoutTicks = 800)
    public static void twoVesselsPassAtOnce(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip first = new Trip(helper, 6);
        Trip second = new Trip(helper, 7);
        ServerPlayer[] pilots = new ServerPlayer[2];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    first.site.loaded();
                    second.site.loaded();
                })
                .thenExecute(() -> {
                    first.land(TestDeclarations.CRAFT);
                    second.land(TestDeclarations.CRAFT);
                })
                .thenWaitUntil(() -> {
                    first.site.embodied();
                    second.site.embodied();
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    pilots[0] = first.pilot(GameType.SURVIVAL);
                    pilots[1] = second.pilot(GameType.SURVIVAL);
                    first.climbOut();
                    second.climbOut();
                })
                .thenWaitUntil(() -> {
                    first.expectFlying();
                    second.expectFlying();
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue("conducteur".equals(first.seat(pilots[0])), "first pilot " + first.seat(pilots[0]));
                    helper.assertTrue("conducteur".equals(second.seat(pilots[1])), "second " + second.seat(pilots[1]));
                    helper.assertTrue(first.copies() == 1 && second.copies() == 1, "copies");
                    first.close();
                    second.close();
                })
                .thenSucceed();
    }

    /** Qui s'est déconnecté à bord retrouve l'engin là où il est passé. */
    @GameTest(template = "empty", batch = "passageOffline", timeoutTicks = 800)
    public static void aPlayerDisconnectedAboardFindsTheCraftAgain(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 8);
        ServerPlayer[] player = new ServerPlayer[2];
        Entity[] pig = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.TWO_SEATS))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    player[0] = trip.pilot(GameType.SURVIVAL);
                    pig[0] = trip.pig();
                })
                .thenWaitUntil(() -> helper.assertTrue("passager".equals(trip.seat(pig[0])), "the pig is not seated"))
                .thenExecute(() -> {
                    player[0].server.getPlayerList().remove(player[0]);
                    trip.climbOut();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenIdle(10)
                .thenExecute(() -> player[1] = trip.rejoin(player[0].getUUID()))
                .thenWaitUntil(() -> helper.assertTrue(player[1].level() == trip.zone
                        && "conducteur".equals(trip.seat(player[1])),
                        "in " + player[1].level().dimension().location() + " on " + trip.seat(player[1])))
                // L'équipier resté connecté, une créature, est parti avec l'engin pendant que lui était absent.
                .thenWaitUntil(() -> helper.assertTrue(trip.zone.getEntity(pig[0].getUUID()) != null
                        && "passager".equals(trip.seat(trip.zone.getEntity(pig[0].getUUID()))),
                        "the pig is on " + trip.whereIs(pig[0])))
                .thenExecute(trip::close)
                .thenSucceed();
    }

    /** Le corps d'un mod, avec ses attaches, passe par la même logique : sans AxionEngine aussi. */
    @GameTest(template = "empty", batch = "passageModBody", timeoutTicks = 800)
    public static void aModBodyPassesToo(GameTestHelper helper) {
        Trip trip = new Trip(helper, 9);
        List<String> undocked = new ArrayList<>();
        Consumer<VesselUndockEvent> undock = event -> {
            if (event.vessel().id().equals(trip.id)) {
                undocked.add(event.link().socket());
            }
        };
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.land(TestDrone.TYPE))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselUndockEvent.class, undock);
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    drone.links.add(BodyLink.builder("winch").otherBody(UUID.randomUUID()).build());
                    drone.location = new WorldPos(OVERWORLD, drone.location.position().plus(new Vec3d(0, 320, 0)),
                            drone.location.orientation());
                })
                .thenWaitUntil(trip::expectFlying)
                .thenIdle(10)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(undock);
                    PilotableBody body = trip.body();
                    helper.assertTrue(body.location().dimension().equals(ZONE), "drone in " + body.location());
                    helper.assertTrue(undocked.equals(List.of("winch")) && body.links().isEmpty(),
                            "undocked " + undocked + ", still " + body.links());
                    trip.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "passageTakeoff", timeoutTicks = 800)
    public static void takeoffCanBeRefusedAndLandingIsAnnouncedOnce(GameTestHelper helper) {
        Trip trip = new Trip(helper, 10);
        int[] takeoffs = new int[1];
        int[] landings = new int[1];
        boolean[] refuse = {true};
        Consumer<TakeoffEvent> takeoff = event -> {
            if (event.vessel().id().equals(trip.id)) {
                takeoffs[0]++;
                event.setCanceled(refuse[0]);
            }
        };
        Consumer<LandingEvent> landing = event -> {
            if (event.vessel().id().equals(trip.id)) {
                landings[0]++;
            }
        };
        TestDrone[] drone = new TestDrone[1];
        double[] ground = new double[1];
        helper.startSequence()
                .thenWaitUntil(trip.site::loaded)
                .thenExecute(() -> trip.land(TestDrone.TYPE))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TakeoffEvent.class, takeoff);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LandingEvent.class, landing);
                    drone[0] = TestDrone.CRAFTS.get(trip.id);
                    drone[0].grounded = true;
                    ground[0] = drone[0].location.position().y();
                })
                .thenIdle(15)
                .thenExecute(() -> drone[0].lift(5))
                .thenWaitUntil(() -> helper.assertTrue(takeoffs[0] == 1, takeoffs[0] + " takeoffs"))
                .thenExecute(() -> {
                    helper.assertTrue(Math.abs(drone[0].location.position().y() - ground[0]) < 0.1,
                            "a refused takeoff left it at " + drone[0].location.position().y());
                    drone[0].grounded = true;
                    refuse[0] = false;
                })
                .thenIdle(15)
                .thenExecute(() -> {
                    helper.assertTrue(landings[0] == 0, "a refused takeoff then announced a landing");
                    drone[0].lift(5);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(takeoffs[0] == 2, takeoffs[0] + " takeoffs");
                    drone[0].lift(-5);
                    drone[0].grounded = true;
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(takeoff);
                    MinecraftForge.EVENT_BUS.unregister(landing);
                    helper.assertTrue(landings[0] == 1, landings[0] + " landings");
                    trip.close();
                })
                .thenSucceed();
    }

    @SuppressWarnings("unchecked")
    private static <T extends Event> void listen(Class<T> type, Consumer<Event> listener) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, (Consumer<T>) listener);
    }

    /** Un véhicule posé sur son sol, et ce qu'on en lit d'un monde à l'autre. */
    private static final class Trip {
        private final GameTestHelper helper;
        final AxionBodyGameTests.Site site;
        final SpaceService space;
        final VesselService vessels;
        final ServerLevel zone;
        UUID id;
        UUID key;
        private final List<ServerPlayer> players = new ArrayList<>();
        private final List<Entity> others = new ArrayList<>();

        Trip(GameTestHelper helper, int number) {
            this.helper = helper;
            this.site = new AxionBodyGameTests.Site(helper, 20 + number);
            this.space = SpaceApi.require(helper.getLevel().getServer());
            this.vessels = space.vessels();
            this.zone = helper.getLevel().getServer().getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "test_zone")));
            // Un essai tombé ne laisse rien au suivant.
            vessels.all().stream().filter(v -> v.state() instanceof VesselState.Flying)
                    .map(fr.eriniumgroup.space.api.vessels.Vessel::id).toList().forEach(vessels::remove);
            List.copyOf(zone.players()).forEach(player -> {
                player.stopRiding();
                player.server.getPlayerList().remove(player);
            });
        }

        void vessel(Id type) {
            id = vessels.request(type).at(Destination.orbit(HOME)).create().id();
        }

        void land(Id type) {
            site.land(type);
            id = site.id;
        }

        VesselState state() {
            return vessels.get(id).orElseThrow().state();
        }

        PilotableBody body() {
            return (PilotableBody) vessels.bodyOf(id)
                    .orElseThrow(() -> new GameTestAssertException("no body for " + id));
        }

        Assembly assembly() {
            if (key == null) {
                key = body().key().orElseThrow();
            }
            return AxionApi.get().assemblies().byId(key)
                    .orElseThrow(() -> new GameTestAssertException("the craft " + key + " is gone"));
        }

        /** Les engins qui portent l'identité de ce véhicule, tous mondes confondus. */
        int copies() {
            int found = 0;
            for (ServerLevel level : helper.getLevel().getServer().getAllLevels()) {
                found += (int) AxionApi.get().assemblies().all(level).stream()
                        .filter(a -> a.customData().get("eriniumspace")
                                .map(bytes -> new String(bytes).equals(id.toString())).orElse(false))
                        .count();
            }
            return found;
        }

        static List<String> contents(Assembly craft) {
            List<String> all = new ArrayList<>();
            all.add("data " + craft.customData().get("eriniumspace_test").map(java.util.Arrays::toString));
            all.add("sport " + craft.variables().getBoolean("sport"));
            all.add("battery " + Math.round(craft.energy().battery()));
            craft.energy().stores().forEach(s -> all.add(s.name() + " " + Math.round(s.amount())));
            return all;
        }

        ServerPlayer pilot(GameType mode) {
            key = body().key().orElse(null);
            ServerPlayer player = TestPlayers.connected(helper);
            players.add(player);
            player.setGameMode(mode);
            beside(player);
            vessels.transfer(id, Owner.player(player.getUUID()));
            helper.assertTrue(vessels.board(id, player, CrewMember.PILOT), "not aboard");
            return player;
        }

        private void beside(Entity entity) {
            WorldPos at = body().location();
            ServerLevel level = at.dimension().equals(OVERWORLD) ? site.level : zone;
            if (entity instanceof ServerPlayer player) {
                player.teleportTo(level, at.position().x() + 2, at.position().y(), at.position().z(), 0, 0);
            } else {
                entity.setPos(at.position().x() + 2, at.position().y(), at.position().z());
            }
        }

        ServerPlayer rejoin(UUID player) {
            ServerPlayer back = TestPlayers.connected(helper, player);
            players.add(back);
            return back;
        }

        Entity pig() {
            Pig pig = EntityType.PIG.create(site.level);
            pig.setNoAi(true);
            beside(pig);
            site.level.addFreshEntity(pig);
            others.add(pig);
            helper.assertTrue(vessels.board(id, pig, CrewMember.PASSENGER), "the pig is not aboard");
            return pig;
        }

        ArmorStand standing() {
            ArmorStand stand = EntityType.ARMOR_STAND.create(site.level);
            Vec3d at = body().location().position();
            stand.setPos(at.x(), at.y() + 2, at.z());
            site.level.addFreshEntity(stand);
            others.add(stand);
            return stand;
        }

        /** Le monde où se trouve cette créature, pour dire où elle est restée. */
        String whereIs(Entity entity) {
            for (ServerLevel level : helper.getLevel().getServer().getAllLevels()) {
                if (level.getEntity(entity.getUUID()) != null) {
                    return level.dimension().location().toString();
                }
            }
            return "no world";
        }

        String seat(Entity entity) {
            PilotableBody body = (PilotableBody) vessels.bodyOf(id).orElse(null);
            return body == null ? null : body.seats().stream()
                    .filter(seat -> body.occupant(seat.name()).filter(entity.getUUID()::equals).isPresent())
                    .map(seat -> seat.name()).findFirst().orElse(null);
        }

        /** Au-dessus de l'altitude de sortie, en montant. */
        void climbOut() {
            PilotableBody body = body();
            WorldPos at = body.location();
            body.moveTo(new WorldPos(at.dimension(),
                    new Vec3d(at.position().x(), 510, at.position().z()), at.orientation()), false);
            body.setMotion(new Vec3d(0, 30, 0), Vec3d.ZERO);
        }

        void forceZone(Vec3d at) {
            int x = (int) Math.floor(at.x()) >> 4;
            int z = (int) Math.floor(at.z()) >> 4;
            for (int i = -1; i <= 1; i++) {
                for (int j = -1; j <= 1; j++) {
                    zone.setChunkForced(x + i, z + j, true);
                }
            }
        }

        void expectFlying() {
            helper.assertTrue(state() instanceof VesselState.Flying, "state " + state());
            helper.assertTrue(body().location().dimension().equals(ZONE), "body in " + body().location().dimension());
        }

        void flyingWithBody() {
            expectFlying();
            helper.assertTrue(!body().seats().isEmpty(), "no seats yet");
        }

        void expectLanded() {
            helper.assertTrue(state() instanceof VesselState.Landed, "state " + state());
            helper.assertTrue(body().location().dimension().equals(OVERWORLD), "body in " + body().location());
        }

        void endTrip() {
            VesselState.Travelling leg = (VesselState.Travelling) state();
            var clock = SpaceServer.get().simulation().clock();
            clock.advance(Math.max(0, leg.arrival() - clock.time()) / clock.rate() + 1);
            SpaceServer.get().finishTrips();
        }

        void close() {
            if (id != null && vessels.get(id).isPresent()) {
                vessels.remove(id);
            }
            TestDrone.CRAFTS.remove(id);
            others.forEach(entity -> {
                for (ServerLevel level : helper.getLevel().getServer().getAllLevels()) {
                    Entity now = level.getEntity(entity.getUUID());
                    if (now != null) {
                        now.discard();
                    }
                }
            });
            players.forEach(player -> {
                if (player.server.getPlayerList().getPlayer(player.getUUID()) == player) {
                    player.stopRiding();
                    player.server.getPlayerList().remove(player);
                }
            });
            site.close();
        }
    }
}
