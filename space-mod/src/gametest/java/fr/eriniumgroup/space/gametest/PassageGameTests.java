package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.EnergyStore;
import dev.axion.api.attach.Attachments;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.vessels.ForwardingPilotableBody;
import fr.eriniumgroup.space.api.layouts.LayoutService;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.regions.CellSpace;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.AtmosphereEntry;
import fr.eriniumgroup.space.api.event.AtmosphereEntryEvent;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.api.event.AtmosphereExitEvent;
import fr.eriniumgroup.space.api.event.LandingEvent;
import fr.eriniumgroup.space.api.event.TakeoffEvent;
import fr.eriniumgroup.space.api.event.VesselArriveEvent;
import fr.eriniumgroup.space.api.event.VesselDockEvent;
import fr.eriniumgroup.space.api.event.VesselLinkEvent;
import fr.eriniumgroup.space.api.event.VesselTowEvent;
import fr.eriniumgroup.space.api.event.VesselTowLoadEvent;
import fr.eriniumgroup.space.api.event.VesselUndockEvent;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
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
import org.joml.Quaternionf;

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

    /** Le plus de ticks d'une chute gardés pour dire pourquoi un essai tombe. */
    private static final int HISTORY = 40;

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
                .thenWaitUntil(trip::loaded)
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
                // Un engin que Minecraft cache le temps que son chunk voisin se charge n'est pas perdu : on attend qu'il se montre,
                // et de même de qui est debout dessus.
                .thenWaitUntil(trip::oneCopy)
                .thenWaitUntil(() -> helper.assertTrue(trip.zone.getEntity(standing[0].getUUID()) != null,
                        "the one standing on it was left in " + trip.whereIs(standing[0])))
                .thenExecute(() -> {
                    Assembly craft = trip.assembly();
                    helper.assertTrue(craft.id().equals(trip.key), "another craft: " + craft.id());
                    trip.neverTwo();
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
                .thenWaitUntil(trip::loaded)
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
                .thenWaitUntil(trip::loaded)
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
                // Un engin que Minecraft cache le temps que son chunk voisin se charge n'est pas perdu : on attend qu'il se montre.
                .thenWaitUntil(trip::oneCopy)
                .thenExecute(() -> {
                    helper.assertTrue(arrived[0] > 290 && arrived[0] <= 301, "arrived at y " + arrived[0]);
                    helper.assertTrue(arrived[1] >= -21, "falling at " + arrived[1]);
                    trip.neverTwo();
                    trip.close();
                })
                .thenSucceed();
    }

    /** Un astre écrit comment on entre chez lui ; un mod a le dernier mot sur la vitesse et l'assiette. */
    @GameTest(template = "empty", batch = "passageEntryBody", timeoutTicks = 800)
    public static void anEntryFollowsWhatTheBodyWritesAndWhatAModDecides(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 34);
        Body home = trip.space.universe().body(HOME).orElseThrow();
        double[] proposed = new double[1];
        double[] arrived = new double[1];
        List<String> history = new ArrayList<>();
        Consumer<Event> decide = event -> {
            if (event instanceof AtmosphereEntryEvent entry && entry.vessel().map(v -> v.id().equals(trip.id))
                    .orElse(false)) {
                proposed[0] = entry.velocity().apply(new fr.eriniumgroup.space.core.coordinates.Vec3d(5, -100, 0)).y();
                entry.setVelocity(before -> new fr.eriniumgroup.space.core.coordinates.Vec3d(0, -35, 0));
            }
        };
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                // Au-delà de 3 rayons de Terra (10 000 m) : il vole, un pilote monte (un engin n'est simulé que près d'un joueur).
                .thenExecute(() -> {
                    trip.vessel(TestDeclarations.CRAFT);
                    trip.vessels.fly(trip.id, Ref.body(HOME), new Vec3d(0, 40_000, 0));
                })
                .thenWaitUntil(trip::flyingWithBody)
                .thenExecute(() -> trip.pilot(GameType.SURVIVAL))
                .thenIdle(10)
                .thenExecute(() -> {
                    // À 3 rayons et 60 m/s, écrits par l'astre.
                    trip.space.bodies().put(AtmosphereEntry.KEY.set(home.toBuilder(), AtmosphereEntry.builder()
                            .factor(3).speed(60).build()).build());
                    listen(AtmosphereEntryEvent.class, decide);
                    trip.vessels.fly(trip.id, Ref.body(HOME), new Vec3d(0, 25_000, 0));
                    // La chute tick par tick, dite si l'essai tombe.
                    helper.onEachTick(() -> {
                        if (history.size() < HISTORY && trip.state() instanceof VesselState.Landed) {
                            var body = trip.body();
                            var v = body.velocity();
                            history.add(String.format(java.util.Locale.ROOT, "%d: y=%.1f v=(%.2f, %.2f, %.2f)",
                                    helper.getTick(), body.location().position().y(), v.x(), v.y(), v.z()));
                        }
                    });
                })
                .thenWaitUntil(trip::expectLanded)
                // La plus vite chute lue dans la demi-seconde : le moteur physique la prend un peu après, puis l'air la freine.
                .thenExecute(() -> {
                    for (int after = 1; after <= 10; after++) {
                        helper.runAfterDelay(after,
                                () -> arrived[0] = Math.min(arrived[0], trip.body().velocity().y()));
                    }
                })
                .thenIdle(11)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(decide);
                    trip.space.bodies().reset(HOME);
                    helper.assertTrue(proposed[0] == -60, "the body writes 60 m/s, the event proposed " + proposed[0]);
                    helper.assertTrue(arrived[0] <= -25, "the mod asked for 35 m/s down, it falls at " + arrived[0]
                            + "; since the arrival, " + history);
                    trip.close();
                })
                .thenSucceed();
    }

    /** Les zones de vol et les espaces à parcelles se déclarent et se retirent en cours de partie. */
    @GameTest(template = "empty", batch = "passageLayouts", timeoutTicks = 800)
    public static void zonesAndParcelSpacesAreDeclaredWhilePlaying(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 36);
        LayoutService layouts = trip.space.layouts();
        Id file = Id.parse("eriniumspace:test");
        Id mine = Id.parse("eriniumspace:test_code");
        Id probe = Id.parse("eriniumspace:seed_probe");
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    FlightZone written = layouts.flightZones().get(file);
                    helper.assertTrue(written != null && written.scale() == 20, "zones " + layouts.flightZones());
                    trip.vessel(TestDeclarations.HULL);
                    var far = new fr.eriniumgroup.space.core.coordinates.Vec3d(0, 40_000, 0);
                    helper.assertTrue(layouts.removeFlightZone(file), "not removed");
                    try {
                        trip.vessels.fly(trip.id, Ref.body(HOME), far);
                        helper.fail("flew without a zone");
                    } catch (SpaceRefusedException e) {
                        helper.assertTrue(e.reason().equals(SpaceRefusedException.UNREACHABLE), "refused " + e);
                    }
                    layouts.putFlightZone(mine, new FlightZone(written.dimension(), written.system(), 16384, 128, 40,
                            2000, 4000));
                    trip.vessels.fly(trip.id, Ref.body(HOME), far);
                    helper.assertTrue(trip.state() instanceof VesselState.Flying flying
                            && flying.at().dimension().equals(written.dimension()), "state " + trip.state());
                    trip.vessels.park(trip.id, Destination.orbit(HOME));
                    layouts.removeFlightZone(mine);
                    helper.assertTrue(layouts.resetFlightZone(file), "nothing to reset");
                    helper.assertTrue(layouts.flightZones().equals(Map.of(file, written)),
                            "zones " + layouts.flightZones());

                    layouts.putCellSpace(mine, new CellSpace(probe, 4096, 32, 80, false));
                    Region region = trip.space.regions().request(RegionGameTests.PLAIN).inSpace(mine, 1, 1).create();
                    Box box = region.boxes().get(0);
                    helper.assertTrue(region.dimension().equals(probe) && box.maxX() - box.minX() == 31,
                            "region " + region.dimension() + " " + box);
                    trip.space.regions().remove(region.id());
                    helper.assertTrue(layouts.removeCellSpace(mine) && !layouts.cellSpaces().containsKey(mine),
                            "spaces " + layouts.cellSpaces());
                    layouts.resetCellSpace(mine);
                    trip.close();
                })
                .thenSucceed();
    }

    /** Le rangement d'une zone est celui qu'elle nomme, et ses distances sont les siennes. */
    @GameTest(template = "empty", batch = "passageGrouping", timeoutTicks = 800)
    public static void aZoneArrangesItsVesselsItsOwnWay(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 37);
        LayoutService layouts = trip.space.layouts();
        Id file = Id.parse("eriniumspace:test");
        FlightZone written = layouts.flightZones().get(file);
        var far = new fr.eriniumgroup.space.core.coordinates.Vec3d(0, 40_000, 0);
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    // Des distances qui ne conviennent pas au rangement du moteur : la zone est écartée.
                    layouts.putFlightZone(file, new FlightZone(written.dimension(), written.system(), 16384, 128, 20,
                            2000, 4000, new FlightZone.Grouping(Optional.empty(), OptionalDouble.of(3000),
                                    OptionalDouble.of(3500), OptionalDouble.empty(), OptionalDouble.empty())));
                    trip.vessel(TestDeclarations.CRAFT);
                    try {
                        trip.vessels.fly(trip.id, Ref.body(HOME), far);
                        helper.fail("flew in a refused zone");
                    } catch (SpaceRefusedException e) {
                        helper.assertTrue(e.reason().equals(SpaceRefusedException.UNREACHABLE), "refused " + e);
                    }
                    layouts.putFlightZone(file, new FlightZone(written.dimension(), written.system(), 16384, 128, 20,
                            2000, 4000, FlightZone.Grouping.of(TestDeclarations.LANE)));
                    trip.vessels.fly(trip.id, Ref.body(HOME), far);
                })
                .thenWaitUntil(() -> {
                    trip.flyingWithBody();
                    var at = trip.body().location().position();
                    helper.assertTrue(Math.abs(at.x() - 40) < 1 && Math.abs(at.z() - 24) < 1, "at " + at);
                })
                .thenExecute(() -> {
                    trip.close();
                    layouts.resetFlightZone(file);
                })
                .thenSucceed();
    }

    /** Un corps qui ne dure pas peut emmener son équipage en trajet, s'il le demande. */
    @GameTest(template = "empty", batch = "passageCrewed", timeoutTicks = 800)
    public static void aBodyThatDoesNotLastMayCarryItsCrewOnATrip(GameTestHelper helper) {
        Trip trip = new Trip(helper, 38);
        ServerPlayer[] pilot = new ServerPlayer[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDrone.CREWED))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenIdle(5)
                .thenExecute(() -> {
                    pilot[0] = trip.pilot(GameType.SURVIVAL);
                    TestDrone.CRAFTS.get(trip.id).riding.add(pilot[0]);
                    trip.vessels.travel(trip.id, Destination.orbit(MOON));
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(trip.state() instanceof VesselState.Travelling, "state " + trip.state());
                    helper.assertTrue(trip.body().location().dimension().equals(ZONE), "drone in " + trip.body().location());
                    helper.assertTrue(pilot[0].level() == trip.zone, "pilot in " + pilot[0].level().dimension().location());
                })
                .thenExecute(() -> {
                    TestDrone.CRAFTS.get(trip.id).riding.add(pilot[0]);
                    trip.endTrip();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenExecute(() -> trip.close())
                .thenSucceed();
    }

    /** Un mod complète un corps qui n'est pas le sien, et le rang choisit entre deux fournisseurs. */
    @GameTest(template = "empty", batch = "passageDressed", timeoutTicks = 400)
    public static void aModCompletesABodyAndRanksProviders(GameTestHelper helper) {
        Trip trip = new Trip(helper, 39);
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDrone.DRESSED))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenIdle(5)
                .thenExecute(() -> {
                    TestDrone under = TestDrone.CRAFTS.get(trip.id);
                    helper.assertTrue(!under.liar, "the provider of the lower rank was asked first");
                    helper.assertTrue(trip.body() instanceof ForwardingPilotableBody dressed
                            && dressed.delegate() == under, "not dressed: " + trip.body());
                    helper.assertTrue(trip.body().grounded() && !under.grounded, "the decorator is not asked");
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
                .thenWaitUntil(trip::loaded)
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
                .thenWaitUntil(trip::loaded)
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
                // Un engin que Minecraft cache le temps que son chunk voisin se charge n'est pas perdu : on attend qu'il se montre.
                .thenWaitUntil(trip::oneCopy)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(refuse);
                    trip.expectLanded();
                    helper.assertTrue(trip.body().location().dimension().equals(OVERWORLD), "the craft left");
                    helper.assertTrue(pilot[0].level() == trip.site.level && "conducteur".equals(trip.seat(pilot[0])),
                            "the pilot is in " + pilot[0].level().dimension().location() + " on "
                                    + trip.seat(pilot[0]));
                    trip.neverTwo();
                    helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty(), "the note stayed");
                    trip.close();
                })
                .thenSucceed();
    }

    /**
     * Arrêté entre la note et la copie, ou après la copie : la note est résolue par l'endroit où est l'engin. Le véhicule
     * a déjà l'état d'arrivée quand la note s'écrit (c'est ce que fait {@code passTo}) : resté au départ, il doit
     * retrouver son état d'avant.
     */
    @GameTest(template = "empty", batch = "passageInterrupted", timeoutTicks = 800)
    public static void anInterruptedPassageResolvesByWhereTheCraftIs(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 4);
        VesselState.Flying[] arrival = new VesselState.Flying[1];
        VesselState[] departure = new VesselState[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    Vec3d in = new Vec3d(5 * 16384 + 0.5, 128, 0.5);
                    trip.forceZone(in);
                    departure[0] = trip.state();
                    arrival[0] = new VesselState.Flying(Ref.body(HOME), new Vec3d(0, 25_000, 0),
                            fr.eriniumgroup.space.core.coordinates.Quat.IDENTITY, Vec3d.ZERO,
                            new WorldPos(ZONE, in, fr.eriniumgroup.space.core.coordinates.Quat.IDENTITY));
                    SpaceServer.get().forcePassageNote(trip.id, departure[0], arrival[0], OVERWORLD);
                    helper.assertTrue(trip.state() instanceof VesselState.Flying, "the vessel does not say it left");
                    SpaceServer.get().restartPassages();
                })
                .thenWaitUntil(() -> helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty(),
                        "the note stayed"))
                .thenExecute(() -> {
                    // La copie n'a pas eu lieu : le véhicule retrouve son état d'avant, l'engin est resté.
                    trip.expectLanded();
                    helper.assertTrue(sameSurface(trip.state(), departure[0]), "state " + trip.state());
                    SpaceServer.get().forcePassageNote(trip.id, departure[0], arrival[0], OVERWORLD);
                    Vec3d at = arrival[0].at().position();
                    trip.assembly().entity().teleportTo(trip.zone, at.x(), at.y(), at.z(), java.util.Set.of(), 0, 0);
                    SpaceServer.get().restartPassages();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenWaitUntil(() -> helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty(),
                        "the note stayed"))
                // Un engin que Minecraft cache le temps que son chunk voisin se charge n'est pas perdu : on attend qu'il se montre.
                .thenWaitUntil(trip::oneCopy)
                .thenExecute(() -> {
                    trip.neverTwo();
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
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    pilot[0] = trip.pilot(GameType.SURVIVAL);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselArriveEvent.class, arrive);
                    // Le voile écrit par l'astre quitté habille aussi le départ d'un trajet.
                    Body home = trip.space.universe().body(HOME).orElseThrow();
                    trip.space.bodies().put(AtmosphereEntry.KEY.set(home.toBuilder(), AtmosphereEntry.builder()
                            .effect(Id.parse("eriniumspace:test_departure")).build()).build());
                    List<SpaceNetwork.Transit> packets = new ArrayList<>();
                    TestPlayers.drainTransits(pilot[0], packets);
                    packets.clear();
                    trip.vessels.travel(trip.id, Destination.orbit(MOON));
                    TestPlayers.drainTransits(pilot[0], packets);
                    trip.space.bodies().reset(HOME);
                    helper.assertTrue(packets.stream().anyMatch(packet -> packet.effect() != null
                            && packet.effect().toString().equals("eriniumspace:test_departure")
                            && packet.data().getBoolean("exit")), "departure veil " + packets);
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
        List<String> trace = new ArrayList<>();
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
                // Jamais deux engins pour un véhicule, à aucun tick. Un engin que Minecraft cache le temps que son chunk
                // voisin se charge (les cases de la zone sont sur un bord de chunk : une dérive d'un milliardième le
                // fait changer de chunk) n'est pas un doublon : le décompte attend qu'il se montre.
                .thenExecuteFor(20, () -> {
                    trace.add(first.sample(pilots[0]));
                    trace.add("   second: " + second.sample(pilots[1]));
                    helper.assertTrue(first.copies() <= 1 && second.copies() <= 1,
                            "duplicate: " + first.copies() + " and " + second.copies() + " " + trace);
                })
                .thenWaitUntil(() -> {
                    if (trace.size() < 120) {
                        trace.add(first.sample(pilots[0]));
                    }
                    helper.assertTrue(first.copies() == 1 && second.copies() == 1, "copies: " + first.copies() + " and "
                            + second.copies() + " [" + first.census() + "] [" + second.census() + "] " + trace);
                })
                .thenExecute(() -> {
                    helper.assertTrue(first.mostCopies <= 1 && second.mostCopies <= 1, "duplicate: " + first.mostCopies
                            + " and " + second.mostCopies + " " + trace);
                    if (trace.stream().anyMatch(line -> line.contains("copies 0"))) {
                        EriniumSpace.LOGGER.info("[gametest] a craft was hidden, then came back: {}", trace);
                    }
                    helper.assertTrue("conducteur".equals(first.seat(pilots[0])), "first pilot " + first.seat(pilots[0]));
                    helper.assertTrue("conducteur".equals(second.seat(pilots[1])), "second " + second.seat(pilots[1]));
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
                .thenWaitUntil(trip::loaded)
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
                .thenWaitUntil(trip::loaded)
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

    /** Un passage qui échoue après le voile le lève : sans cela le client reste sous l'écran blanc jusqu'à son délai. */
    @GameTest(template = "empty", batch = "passageVeil", timeoutTicks = 600)
    public static void aFailedPassageLiftsTheVeil(GameTestHelper helper) {
        Trip trip = new Trip(helper, 12);
        List<Byte> stages = new ArrayList<>();
        ServerPlayer[] player = new ServerPlayer[1];
        int[] refused = new int[1];
        Consumer<VesselUndockEvent> refuse = event -> {
            if (event.vessel().id().equals(trip.id)) {
                refused[0]++;
                event.setCanceled(true);
            }
        };
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDrone.TYPE))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselUndockEvent.class, refuse);
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    drone.links.add(BodyLink.builder("winch").otherBody(UUID.randomUUID()).build());
                    player[0] = trip.rider(drone);
                    trip.lift(drone);
                })
                .thenWaitUntil(() -> {
                    TestPlayers.drainStages(player[0], stages);
                    helper.assertTrue(stages.contains(SpaceNetwork.TRANSIT_SWAP) && refused[0] > 0,
                            "no passage tried yet: " + stages);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    TestPlayers.drainStages(player[0], stages);
                    MinecraftForge.EVENT_BUS.unregister(refuse);
                    int swap = stages.indexOf(SpaceNetwork.TRANSIT_SWAP);
                    helper.assertTrue(stages.size() > swap + 1 && stages.get(swap + 1) == SpaceNetwork.TRANSIT_ABORT,
                            "the veil was not lifted: " + stages);
                    helper.assertTrue(!stages.contains(SpaceNetwork.TRANSIT_ARRIVED), "arrived: " + stages);
                    helper.assertTrue(player[0].level() == trip.site.level, "the rider left");
                    trip.expectLanded();
                    trip.close();
                })
                .thenSucceed();
    }

    /**
     * Un corps qui dure mais ne sait pas changer de monde n'est pas touché : ni attache défaite, ni événement, ni
     * équipier qui descend, à chaque nouvelle tentative.
     */
    @GameTest(template = "empty", batch = "passageStuck", timeoutTicks = 800)
    public static void aLastingBodyThatCannotChangeWorldIsLeftAlone(GameTestHelper helper) {
        Trip trip = new Trip(helper, 13);
        List<Byte> stages = new ArrayList<>();
        ServerPlayer[] player = new ServerPlayer[1];
        int[] undocked = new int[1];
        int[] exits = new int[1];
        long[] started = new long[1];
        Consumer<VesselUndockEvent> undock = event -> {
            if (event.vessel().id().equals(trip.id)) {
                undocked[0]++;
            }
        };
        Consumer<Event> exit = event -> {
            if (event instanceof AtmosphereExitEvent leaving
                    && leaving.vessel().map(v -> v.id().equals(trip.id)).orElse(false)) {
                exits[0]++;
            }
        };
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDrone.STUCK))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselUndockEvent.class, undock);
                    listen(AtmosphereExitEvent.class, exit);
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    drone.links.add(BodyLink.builder("winch").otherBody(UUID.randomUUID()).build());
                    player[0] = trip.rider(drone);
                    trip.lift(drone);
                    started[0] = helper.getTick();
                })
                // Deux tentatives au moins : le moteur réessaie toutes les 100 ticks.
                .thenWaitUntil(() -> helper.assertTrue(exits[0] >= 2, exits[0] + " attempts"))
                .thenExecute(() -> {
                    // Une tentative par délai de reprise, pas une à chaque balayage (tous les dix ticks).
                    helper.assertTrue(helper.getTick() - started[0] >= 100, exits[0] + " exit events in "
                            + (helper.getTick() - started[0]) + " ticks: the exit is retried at every scan");
                    TestPlayers.drainStages(player[0], stages);
                    MinecraftForge.EVENT_BUS.unregister(undock);
                    MinecraftForge.EVENT_BUS.unregister(exit);
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    helper.assertTrue(undocked[0] == 0, undocked[0] + " undock events for a passage that cannot happen");
                    helper.assertTrue(drone.docked.isEmpty() && drone.links.size() == 1,
                            "the links were touched: " + drone.docked);
                    helper.assertTrue(player[0].level() == trip.site.level, "the rider was moved");
                    // Chaque tentative qui a levé le voile le baisse aussitôt : un SWAP est toujours suivi d'un ABORT.
                    for (int i = 0; i < stages.size(); i++) {
                        helper.assertTrue(stages.get(i) != SpaceNetwork.TRANSIT_SWAP || i + 1 < stages.size()
                                && stages.get(i + 1) == SpaceNetwork.TRANSIT_ABORT, "veil left on: " + stages);
                    }
                    trip.expectLanded();
                    trip.close();
                })
                .thenSucceed();
    }

    /**
     * Un trajet d'un corps qui ne dure pas ne l'emmène pas dans la zone de vol : il est retiré, comme avant, et son
     * équipage reste où il est au lieu d'être jeté à l'altitude de sortie sans rien dessous.
     */
    @GameTest(template = "empty", batch = "passagePlain", timeoutTicks = 600)
    public static void aTripOfABodyThatDoesNotLastLeavesTheCrewWhereItIs(GameTestHelper helper) {
        Trip trip = new Trip(helper, 14);
        List<Byte> stages = new ArrayList<>();
        ServerPlayer[] player = new ServerPlayer[1];
        int[] undocked = new int[1];
        Consumer<VesselUndockEvent> undock = event -> {
            if (event.vessel().id().equals(trip.id)) {
                undocked[0]++;
            }
        };
        Vec3d[] where = new Vec3d[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDrone.PLAIN))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselUndockEvent.class, undock);
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    drone.links.add(BodyLink.builder("winch").otherBody(UUID.randomUUID()).build());
                    player[0] = trip.rider(drone);
                    where[0] = new Vec3d(player[0].getX(), player[0].getY(), player[0].getZ());
                    trip.vessels.travel(trip.id, Destination.orbit(MOON));
                })
                .thenIdle(60)
                .thenExecute(() -> {
                    TestPlayers.drainStages(player[0], stages);
                    MinecraftForge.EVENT_BUS.unregister(undock);
                    helper.assertTrue(trip.state() instanceof VesselState.Travelling, "state " + trip.state());
                    helper.assertTrue(player[0].level() == trip.site.level, "the crew was moved to "
                            + player[0].level().dimension().location());
                    helper.assertTrue(Math.abs(player[0].getY() - where[0].y()) < 3, "the crew was thrown from "
                            + where[0].y() + " to " + player[0].getY());
                    helper.assertTrue(stages.isEmpty(), "a veil for a passage that does not happen: " + stages);
                    helper.assertTrue(undocked[0] == 0, undocked[0] + " undock events");
                    trip.close();
                })
                .thenSucceed();
    }

    /**
     * Un trajet d'un corps qui dure mais ne sait pas changer de monde est refusé tout de suite : l'état du véhicule ne
     * change pas, ni voile, ni attache défaite, ni équipier qui bouge.
     */
    @GameTest(template = "empty", batch = "passageStuckTrip", timeoutTicks = 600)
    public static void aTripOfABodyThatCannotChangeWorldIsRefusedAtOnce(GameTestHelper helper) {
        Trip trip = new Trip(helper, 23);
        List<Byte> stages = new ArrayList<>();
        ServerPlayer[] player = new ServerPlayer[1];
        int[] undocked = new int[1];
        Consumer<VesselUndockEvent> undock = event -> {
            if (event.vessel().id().equals(trip.id)) {
                undocked[0]++;
            }
        };
        VesselState[] before = new VesselState[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDrone.STUCK))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselUndockEvent.class, undock);
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    drone.links.add(BodyLink.builder("winch").otherBody(UUID.randomUUID()).build());
                    player[0] = trip.rider(drone);
                    before[0] = trip.state();
                    try {
                        trip.vessels.travel(trip.id, Destination.orbit(MOON));
                        helper.fail("the trip was not refused");
                    } catch (SpaceRefusedException e) {
                        helper.assertTrue(e.reason().path().equals("unreachable"), "refused with " + e.reason());
                    }
                    helper.assertTrue(trip.state().equals(before[0]), "the vessel is now " + trip.state());
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    TestPlayers.drainStages(player[0], stages);
                    MinecraftForge.EVENT_BUS.unregister(undock);
                    helper.assertTrue(stages.isEmpty(), "a veil for a trip that was refused: " + stages);
                    helper.assertTrue(undocked[0] == 0, undocked[0] + " undock events");
                    helper.assertTrue(TestDrone.CRAFTS.get(trip.id).docked.isEmpty(), "the links were touched: "
                            + TestDrone.CRAFTS.get(trip.id).docked);
                    helper.assertTrue(player[0].level() == trip.site.level, "the rider was moved");
                    trip.expectLanded();
                    trip.close();
                })
                .thenSucceed();
    }

    /** Une attache défaite pour un passage qui n'a pas eu lieu est refaite, et l'équipage rendu à l'engin. */
    @GameTest(template = "empty", batch = "passageRedock", timeoutTicks = 800)
    public static void aPassageThatFailsAfterTheLinksWereUndoneRestoresThem(GameTestHelper helper) {
        Trip trip = new Trip(helper, 15);
        Trip other = new Trip(helper, 16);
        List<Byte> stages = new ArrayList<>();
        ServerPlayer[] player = new ServerPlayer[1];
        // Un mod laisse l'amarré : l'attache est défaite, comme pour un lien qui ne suit pas.
        Consumer<VesselTowEvent> left = event -> {
            if (event.leader().id().equals(trip.id) || event.vessel().id().equals(trip.id)) {
                event.setFollows(false);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselTowEvent.class, left);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    trip.site.loaded();
                    other.site.loaded();
                })
                .thenExecute(() -> {
                    trip.land(TestDrone.KEPT);
                    other.land(TestDrone.TYPE);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id)
                        && TestDrone.CRAFTS.containsKey(other.id), "no drones yet"))
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    // Il dit pouvoir partir, puis refuse : un autre mod a annulé le changement de monde.
                    drone.liar = true;
                    drone.links.add(BodyLink.builder("winch").otherVessel(other.id)
                            .otherBody(UUID.randomUUID()).otherSocket("hook").build());
                    player[0] = trip.rider(drone);
                    trip.lift(drone);
                })
                .thenWaitUntil(() -> {
                    TestPlayers.drainStages(player[0], stages);
                    helper.assertTrue(stages.contains(SpaceNetwork.TRANSIT_ABORT), "no failed passage yet: " + stages);
                })
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    helper.assertTrue(drone.docked.size() >= 2 && drone.docked.get(0).equals("undock winch")
                            && drone.docked.get(1).equals("dock winch"), "links: " + drone.docked);
                    helper.assertTrue(drone.links.size() == 1 && drone.links.get(0).socket().equals("winch"),
                            "link not restored: " + drone.links);
                    helper.assertTrue(drone.holds.isEmpty(), "the craft stayed held: " + drone.holds);
                    helper.assertTrue(player[0].level() == trip.site.level, "the rider left");
                    trip.expectLanded();
                    MinecraftForge.EVENT_BUS.unregister(left);
                    trip.close();
                    other.close();
                })
                .thenSucceed();
    }

    // Relecture de la tâche 8 : amarrage et passages

    /** Un passage qui échoue refait ce qu'il a défait depuis l'extrémité qui l'avait fait, et le dit à ceux qui l'ont vu défaire. */
    @GameTest(template = "empty", batch = "passageRedockOrigin", timeoutTicks = 900)
    public static void aRefusedPassageRedocksFromTheEndThatMadeTheLinkAndSaysSo(GameTestHelper helper) {
        Trip trip = new Trip(helper, 31);
        UUID[] partner = new UUID[1];
        List<String> undocked = new ArrayList<>();
        List<String> restored = new ArrayList<>();
        int[] asked = new int[1];
        Consumer<VesselUndockEvent> undock = event -> {
            if (event.vessel().id().equals(trip.id)) {
                undocked.add(event.link().socket());
            }
        };
        Consumer<VesselLinkEvent.Restored> back = event -> {
            if (event.vessel().id().equals(trip.id) || event.vessel().id().equals(partner[0])) {
                restored.add(event.vessel().id().equals(trip.id) ? "craft." + event.link().socket()
                        : "partner." + event.link().socket());
            }
        };
        Consumer<VesselDockEvent> dock = event -> {
            if (event.vessel().id().equals(trip.id) || event.vessel().id().equals(partner[0])) {
                asked[0]++;
            }
        };
        // Un mod laisse l'amarré : l'attache est défaite, comme pour un lien qui ne suit pas.
        Consumer<VesselTowEvent> left = event -> {
            if (event.leader().id().equals(trip.id) || event.vessel().id().equals(trip.id)) {
                event.setFollows(false);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselTowEvent.class, left);
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    trip.land(TestDrone.KEPT);
                    partner[0] = trip.site.landAt(TestDrone.TYPE, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id)
                        && TestDrone.CRAFTS.containsKey(partner[0]), "no drones yet"))
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    // Il dit pouvoir partir, puis refuse : un autre mod a annulé le changement de monde.
                    drone.liar = true;
                    drone.links.add(BodyLink.builder("winch").otherVessel(partner[0]).otherBody(UUID.randomUUID())
                            .otherSocket("hook").build());
                    // C'est le partenaire qui a fait l'amarrage : ses paramètres de prise sont ceux qui comptent.
                    DockResult made = trip.vessels.dock(partner[0], "hook", trip.id, "winch");
                    helper.assertTrue(DockResult.DOCKED.equals(made), "docked: " + made);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselUndockEvent.class, undock);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselLinkEvent.Restored.class, back);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselDockEvent.class, dock);
                    trip.lift(drone);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.get(trip.id).docked.size()
                        + TestDrone.CRAFTS.get(partner[0]).docked.size() >= 3, "no failed passage yet: "
                        + TestDrone.CRAFTS.get(trip.id).docked + " " + TestDrone.CRAFTS.get(partner[0]).docked))
                .thenIdle(3)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(undock);
                    MinecraftForge.EVENT_BUS.unregister(back);
                    MinecraftForge.EVENT_BUS.unregister(dock);
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    TestDrone other = TestDrone.CRAFTS.get(partner[0]);
                    helper.assertTrue(drone.docked.equals(List.of("undock winch")), "the link was made again from the "
                            + "end that was in transit: " + drone.docked + " / " + other.docked);
                    helper.assertTrue(other.docked.equals(List.of("dock hook", "dock hook")), "the end that made the link "
                            + "did not make it again: " + other.docked);
                    helper.assertTrue(undocked.equals(List.of("winch")), "undock events " + undocked);
                    helper.assertTrue(restored.size() == 2 && restored.contains("craft.winch")
                            && restored.contains("partner.hook"), "the mods were not told of the link made again: "
                            + restored);
                    helper.assertTrue(asked[0] == 0, "the mods were asked about a dock that is not new");
                    trip.vessels.remove(partner[0]);
                    TestDrone.CRAFTS.remove(partner[0]);
                    MinecraftForge.EVENT_BUS.unregister(left);
                    trip.close();
                })
                .thenSucceed();
    }

    /**
     * AxionEngine : le changement de monde refusé, l'attache revient avec les mêmes données, faite du même côté, et chacun
     * des deux véhicules l'apprend.
     */
    @GameTest(template = "empty", batch = "passageRedockAxion", timeoutTicks = 1200)
    public static void aRefusedWorldChangeGivesTheEngineLinkBackAsItWasAndSaysSo(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 32);
        UUID[] winch = new UUID[1];
        int[] refused = new int[1];
        List<String> undocked = new ArrayList<>();
        List<String> restored = new ArrayList<>();
        int[] asked = new int[1];
        List<Attachments.Attachment> before = new ArrayList<>();
        Consumer<EntityTravelToDimensionEvent> refuse = event -> {
            // Les deux engins de cet essai montent ensemble, d'un seul bloc, et passent tous deux la limite : les deux
            // passages sont refusés. Un autre, encore en route d'un essai d'avant, n'est pas à refuser ici.
            if (event.getEntity().getUUID().equals(trip.assembly().entity().getUUID())
                    || event.getEntity().getUUID().equals(trip.entityOf(winch[0]))) {
                refused[0]++;
                event.setCanceled(true);
            }
        };
        Consumer<VesselUndockEvent> undock = event -> {
            if (event.vessel().id().equals(trip.id) || event.vessel().id().equals(winch[0])) {
                undocked.add(event.link().socket());
            }
        };
        Consumer<VesselLinkEvent.Restored> back = event -> {
            if (event.vessel().id().equals(trip.id) || event.vessel().id().equals(winch[0])) {
                restored.add(event.vessel().id().equals(trip.id) ? "buggy" : "winch");
            }
        };
        Consumer<VesselDockEvent> dock = event -> {
            if (event.vessel().id().equals(trip.id) || event.vessel().id().equals(winch[0])) {
                asked[0]++;
            }
        };
        List<String> broken = new ArrayList<>();
        Consumer<VesselLinkEvent.Broken> lost = event -> {
            if (event.vessel().id().equals(trip.id) || event.vessel().id().equals(winch[0])) {
                broken.add(event.cause());
            }
        };
        // Un mod laisse l'amarré : l'attache est défaite, comme pour un lien qui ne suit pas.
        Consumer<VesselTowEvent> left = event -> {
            if (event.leader().id().equals(trip.id) || event.vessel().id().equals(trip.id)) {
                event.setFollows(false);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselTowEvent.class, left);
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    trip.land(TestDeclarations.CRAFT);
                    winch[0] = trip.site.landAt(TestDeclarations.WINCH, 4);
                })
                .thenWaitUntil(() -> {
                    trip.site.embodied();
                    helper.assertTrue(trip.vessels.bodyOf(winch[0]).filter(PilotableBody.class::isInstance)
                            .map(PilotableBody.class::cast).map(PilotableBody::ready).orElse(false), "no winch yet");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    trip.pilot(GameType.SURVIVAL);
                    // C'est le treuil qui fait l'amarrage : c'est de lui que viennent les paramètres de l'attache.
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselLinkEvent.Broken.class, lost);
                    DockResult made = trip.vessels.dock(winch[0], "sortie_cable", trip.id, "attelage");
                    helper.assertTrue(DockResult.DOCKED.equals(made), "docked: " + made);
                })
                // Le temps que la corde prenne sa longueur et sa tension : c'est ce état-là qui doit revenir.
                .thenIdle(10)
                .thenExecute(() -> {
                    before.addAll(trip.assembly().attachments().list());
                    helper.assertTrue(before.size() == 1, "the link did not hold until the passage: " + before + ", broken "
                            + broken + ", service " + trip.vessels.links(trip.id));
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselUndockEvent.class, undock);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselLinkEvent.Restored.class, back);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselDockEvent.class, dock);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false,
                            EntityTravelToDimensionEvent.class, refuse);
                    trip.climbOut();
                    // Le treuil monte du même pas que l'engin : sans cela la corde, tendue pendant le voile, cède avant le
                    // passage et il n'y a plus d'attache à défaire.
                    trip.vessels.bodyOf(winch[0]).filter(PilotableBody.class::isInstance).map(PilotableBody.class::cast)
                            .ifPresent(body -> body.setMotion(new Vec3d(0, 30, 0), Vec3d.ZERO));
                })
                // Un passage refusé par véhicule : le lien est défait puis refait pour chacun, et dit aux deux à chaque fois.
                .thenWaitUntil(() -> helper.assertTrue(refused[0] > 0 && !undocked.isEmpty()
                        && restored.size() >= 2 * undocked.size(), "passage refused "
                        + refused[0] + " time(s), undock events " + undocked + ", restored " + restored + ", broken " + broken))
                .thenIdle(15)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(undock);
                    MinecraftForge.EVENT_BUS.unregister(back);
                    MinecraftForge.EVENT_BUS.unregister(dock);
                    MinecraftForge.EVENT_BUS.unregister(refuse);
                    MinecraftForge.EVENT_BUS.unregister(lost);
                    helper.assertTrue(broken.isEmpty(), "the link broke on the way: " + broken);
                    List<Attachments.Attachment> after = trip.assembly().attachments().list();
                    helper.assertTrue(before.size() == 1 && after.size() == 1, "attachments " + before + " then " + after);
                    Attachments.Attachment one = before.get(0);
                    Attachments.Attachment now = after.get(0);
                    helper.assertTrue(one.socket().equals(now.socket()) && one.otherSocket().equals(now.otherSocket())
                            && one.other().equals(now.other()) && one.kind().equals(now.kind())
                            && one.owner().equals(now.owner()) && Math.abs(one.length() - now.length()) < 0.5,
                            "the link did not come back as it was: " + one + " then " + now);
                    helper.assertTrue(!undocked.isEmpty() && restored.size() == 2 * undocked.size()
                            && restored.stream().filter("buggy"::equals).count() == undocked.size()
                            && restored.stream().filter("winch"::equals).count() == undocked.size(),
                            "the mods were not told, to both vessels, of each link made again: undocked " + undocked
                                    + ", restored " + restored);
                    helper.assertTrue(asked[0] == 0, "the mods were asked about a dock that is not new");
                    trip.vessels.remove(winch[0]);
                    MinecraftForge.EVENT_BUS.unregister(left);
                    trip.close();
                })
                .thenSucceed();
    }

    /** Un véhicule déjà dans la zone de vol, à l'arrêt et amarré, est déplacé par {@code fly} avec son partenaire. */
    @GameTest(template = "empty", batch = "passageDockedFly", timeoutTicks = 1200)
    public static void aDockedPairPassesAndFliesTogether(GameTestHelper helper) {
        Trip trip = new Trip(helper, 30);
        UUID[] partner = new UUID[1];
        int[] undone = new int[1];
        int[] arrived = new int[1];
        Consumer<VesselUndockEvent> undock = event -> {
            if (event.vessel().id().equals(trip.id) || event.vessel().id().equals(partner[0])) {
                undone[0]++;
            }
        };
        ServerPlayer[] player = new ServerPlayer[1];
        Vec3d[] apart = new Vec3d[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    trip.land(TestDrone.KEPT);
                    partner[0] = trip.site.landAt(TestDrone.KEPT, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id)
                        && TestDrone.CRAFTS.containsKey(partner[0]), "no drones yet"))
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    TestDrone other = TestDrone.CRAFTS.get(partner[0]);
                    DockResult made = trip.vessels.dock(trip.id, "winch", partner[0], "hook");
                    helper.assertTrue(DockResult.DOCKED.equals(made), "docked: " + made);
                    player[0] = trip.rider(other);
                    apart[0] = other.location.position().minus(drone.location.position());
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselUndockEvent.class, undock);
                    trip.lift(drone);
                })
                .thenWaitUntil(() -> {
                    trip.expectFlying();
                    helper.assertTrue(TestDrone.CRAFTS.get(partner[0]).location.dimension().equals(ZONE),
                            "the partner is still in " + TestDrone.CRAFTS.get(partner[0]).location.dimension());
                    helper.assertTrue(player[0].level() == trip.zone, "its rider was left");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    TestDrone other = TestDrone.CRAFTS.get(partner[0]);
                    // Le meneur est monté de 320 blocs avant de partir : l'écart est celui du moment du passage.
                    Vec3d gap = other.location.position().minus(drone.location.position());
                    helper.assertTrue(gap.minus(apart[0].minus(new Vec3d(0, 320, 0))).length() < 0.1,
                            "they arrived " + gap + " apart, from " + apart[0]);
                    helper.assertTrue(trip.vessels.get(partner[0]).orElseThrow().state()
                            instanceof VesselState.Flying, "partner " + trip.vessels.get(partner[0]).orElseThrow()
                            .state());
                    helper.assertTrue(undone[0] == 0, "the link was told undone " + undone[0] + " time(s)");
                    helper.assertTrue(trip.vessels.links(trip.id).size() == 1, "links " + drone.links);
                    helper.assertTrue(drone.holds.equals(other.holds), "holds " + drone.holds + " / " + other.holds);
                    // À l'arrêt dans la zone, puis menés ailleurs : les deux y vont.
                    trip.vessels.park(trip.id, Destination.orbit(HOME));
                    helper.assertTrue(trip.vessels.get(partner[0]).orElseThrow().state()
                            instanceof VesselState.Parked, "partner not parked: "
                            + trip.vessels.get(partner[0]).orElseThrow().state());
                    Vec3d was = other.location.position().minus(drone.location.position());
                    trip.vessels.fly(trip.id, Ref.body(HOME), new Vec3d(5000, 30_000, 0));
                    helper.assertTrue(other.location.position().minus(drone.location.position()).minus(was).length()
                            < 1, "the partner was left: " + other.location + " / " + drone.location);
                    helper.assertTrue(trip.vessels.get(partner[0]).orElseThrow().state()
                            instanceof VesselState.Flying, "partner not flying");
                    MinecraftForge.EVENT_BUS.unregister(undock);
                    trip.vessels.remove(partner[0]);
                    TestDrone.CRAFTS.remove(partner[0]);
                    trip.close();
                })
                .thenSucceed();
    }

    /** Qu'un seul membre ne puisse pas changer de monde, tous restent et restent amarrés. */
    @GameTest(template = "empty", batch = "passageDockedRefused", timeoutTicks = 900)
    public static void aDockedPairStaysWholeWhenOneCannotGo(GameTestHelper helper) {
        Trip trip = new Trip(helper, 34);
        UUID[] partner = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    trip.land(TestDrone.KEPT);
                    partner[0] = trip.site.landAt(TestDrone.KEPT, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id)
                        && TestDrone.CRAFTS.containsKey(partner[0]), "no drones yet"))
                .thenExecute(() -> {
                    DockResult made = trip.vessels.dock(trip.id, "winch", partner[0], "hook");
                    helper.assertTrue(DockResult.DOCKED.equals(made), "docked: " + made);
                    // Il dit pouvoir partir, puis refuse, après que le meneur est passé.
                    TestDrone.CRAFTS.get(partner[0]).liar = true;
                    trip.lift(TestDrone.CRAFTS.get(trip.id));
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.get(trip.id).docked.contains("undock winch"),
                        "no passage tried yet: " + TestDrone.CRAFTS.get(trip.id).docked))
                .thenIdle(3)
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    TestDrone other = TestDrone.CRAFTS.get(partner[0]);
                    helper.assertTrue(drone.location.dimension().equals(OVERWORLD)
                            && other.location.dimension().equals(OVERWORLD), "they went: " + drone.location + " / "
                            + other.location);
                    helper.assertTrue(drone.links.size() == 1, "links " + drone.links + " after " + drone.docked);
                    helper.assertTrue(drone.holds.isEmpty() && other.holds.isEmpty(), "held: " + drone.holds + " / "
                            + other.holds);
                    helper.assertTrue(!SpaceServer.get().passageRunning(partner[0]), "still passing");
                    trip.vessels.remove(partner[0]);
                    TestDrone.CRAFTS.remove(partner[0]);
                    trip.close();
                })
                .thenSucceed();
    }

    /** Arrêté au milieu d'un passage à deux : l'un est arrivé, l'autre le rejoint, et le lien est refait. */
    @GameTest(template = "empty", batch = "passageDockedInterrupted", timeoutTicks = 900)
    public static void anInterruptedConvoyIsBroughtTogetherAndTiedAgain(GameTestHelper helper) {
        Trip trip = new Trip(helper, 35);
        UUID[] partner = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    trip.land(TestDrone.KEPT);
                    partner[0] = trip.site.landAt(TestDrone.KEPT, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id)
                        && TestDrone.CRAFTS.containsKey(partner[0]), "no drones yet"))
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    TestDrone other = TestDrone.CRAFTS.get(partner[0]);
                    WorldPos left = drone.location;
                    WorldPos there = new WorldPos(Id.parse("eriniumspace:test_zone"), new Vec3d(8, 128, 8),
                            left.orientation());
                    WorldPos beside = new WorldPos(there.dimension(), there.position().plus(new Vec3d(4, 0, 0)),
                            left.orientation());
                    // Comme après un arrêt : le meneur est dans l'autre monde, son partenaire est resté, rien n'est lié.
                    drone.location = there;
                    SpaceServer.get().forceConvoyNote(trip.id, partner[0], "winch", "hook",
                            new VesselState.Flying(Ref.body(HOME), new Vec3d(0, 30_000, 0), left.orientation(),
                                    Vec3d.ZERO, there), beside, left.dimension());
                    helper.assertTrue(other.location.dimension().equals(OVERWORLD), "already gone");
                })
                .thenWaitUntil(() -> {
                    TestDrone other = TestDrone.CRAFTS.get(partner[0]);
                    helper.assertTrue(other.location.dimension().equals(ZONE), "the partner is in " + other.location);
                    helper.assertTrue(trip.vessels.links(trip.id).size() == 1, "not tied yet");
                })
                .thenExecute(() -> {
                    helper.assertTrue(trip.vessels.get(partner[0]).orElseThrow().state() instanceof VesselState.Flying,
                            "partner " + trip.vessels.get(partner[0]).orElseThrow().state());
                    helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty()
                            && SpaceServer.get().passagePending(partner[0]).isEmpty(), "the notes stayed");
                    trip.vessels.remove(partner[0]);
                    TestDrone.CRAFTS.remove(partner[0]);
                    trip.close();
                })
                .thenSucceed();
    }

    /** Deux engins d'AxionEngine amarrés quittent leur monde puis y reviennent, amarrés tout du long. */
    @GameTest(template = "empty", batch = "passageDockedAxion", timeoutTicks = 2400)
    public static void aDockedPairOfTheEngineChangesWorldBothWays(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 36);
        UUID[] winch = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    trip.land(TestDeclarations.CRAFT);
                    winch[0] = trip.site.landAt(TestDeclarations.WINCH, 4);
                })
                .thenWaitUntil(() -> {
                    trip.site.embodied();
                    helper.assertTrue(trip.vessels.bodyOf(winch[0]).filter(PilotableBody.class::isInstance)
                            .map(PilotableBody.class::cast).map(PilotableBody::ready).orElse(false), "no winch yet");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    DockResult made = trip.vessels.dock(winch[0], "sortie_cable", trip.id, "attelage");
                    helper.assertTrue(DockResult.DOCKED.equals(made), "docked: " + made);
                })
                .thenIdle(10)
                .thenExecute(() -> trip.vessels.fly(trip.id, Ref.body(HOME), new Vec3d(5000, 30_000, 0)))
                .thenWaitUntil(() -> {
                    trip.flyingWithBody();
                    helper.assertTrue(!SpaceServer.get().passageRunning(trip.id), "still passing");
                    PilotableBody other = (PilotableBody) trip.vessels.bodyOf(winch[0])
                            .orElseThrow(() -> new GameTestAssertException("no winch in the zone"));
                    helper.assertTrue(other.location().dimension().equals(ZONE), "the winch is in "
                            + other.location().dimension());
                    helper.assertTrue(trip.assembly().attachments().list().size() == 1, "not tied: "
                            + trip.assembly().attachments().list());
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(trip.vessels.get(winch[0]).orElseThrow().state() instanceof VesselState.Flying,
                            "winch " + trip.vessels.get(winch[0]).orElseThrow().state());
                    helper.assertTrue(trip.assembly().attachments().list().size() == 1, "the link did not hold");
                    trip.vessels.land(trip.id, HOME, Surface.MAIN, trip.site.at(8));
                })
                .thenWaitUntil(() -> {
                    trip.expectLanded();
                    helper.assertTrue(!SpaceServer.get().passageRunning(trip.id), "still passing back");
                    PilotableBody other = (PilotableBody) trip.vessels.bodyOf(winch[0])
                            .orElseThrow(() -> new GameTestAssertException("no winch back"));
                    helper.assertTrue(other.location().dimension().equals(OVERWORLD), "the winch is in "
                            + other.location().dimension());
                    helper.assertTrue(trip.assembly().attachments().list().size() == 1, "not tied back: "
                            + trip.assembly().attachments().list());
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(trip.vessels.get(winch[0]).orElseThrow().state() instanceof VesselState.Landed,
                            "winch " + trip.vessels.get(winch[0]).orElseThrow().state());
                    helper.assertTrue(trip.assembly().attachments().list().size() == 1, "the link did not hold back");
                    trip.vessels.remove(winch[0]);
                    trip.close();
                })
                .thenSucceed();
    }

    /** Un véhicule dont l'engin est entre deux mondes ne s'amarre pas : sa place n'est pas encore celle qu'il aura. */
    @GameTest(template = "empty", batch = "passageDockWhilePassing", timeoutTicks = 900)
    public static void aVesselChangingWorldCannotBeDocked(GameTestHelper helper) {
        Trip trip = new Trip(helper, 33);
        UUID[] partner = new UUID[1];
        DockResult[] result = new DockResult[2];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    trip.land(TestDrone.KEPT);
                    partner[0] = trip.site.landAt(TestDrone.TYPE, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id)
                        && TestDrone.CRAFTS.containsKey(partner[0]), "no drones yet"))
                .thenExecute(() -> trip.lift(TestDrone.CRAFTS.get(trip.id)))
                // Au tick même où le passage est en cours : il peut finir au suivant.
                .thenWaitUntil(() -> {
                    helper.assertTrue(SpaceServer.get().passageRunning(trip.id), "no passage yet");
                    result[0] = trip.vessels.dock(trip.id, "winch", partner[0], "hook");
                    result[1] = trip.vessels.dock(partner[0], "hook", trip.id, "winch");
                })
                .thenExecute(() -> {
                    helper.assertTrue(DockResult.REFUSED.equals(result[0]) && DockResult.REFUSED.equals(result[1]),
                            "docked while changing world: " + result[0] + ", " + result[1]);
                    helper.assertTrue(TestDrone.CRAFTS.get(trip.id).docked.isEmpty()
                            && TestDrone.CRAFTS.get(partner[0]).docked.isEmpty(), "a body was asked to dock");
                    trip.vessels.remove(partner[0]);
                    TestDrone.CRAFTS.remove(partner[0]);
                    trip.close();
                })
                .thenSucceed();
    }

    /**
     * L'engin a tourné pendant le voile : il arrive comme il est au moment de la copie (et non comme il était à la
     * demande), sa vitesse de rotation gardée, et ceux qui sont dessus gardent leur place par rapport à lui.
     */
    @GameTest(template = "empty", batch = "passageTurn", timeoutTicks = 800)
    public static void aCraftArrivesAsItIsWhenTheVeilLifts(GameTestHelper helper) {
        Trip trip = new Trip(helper, 17);
        List<Byte> stages = new ArrayList<>();
        ServerPlayer[] player = new ServerPlayer[1];
        double half = Math.PI / 4;
        Quat quarter = new Quat(0, Math.sin(half), 0, Math.cos(half));
        Vec3d[] aside = new Vec3d[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDrone.TYPE))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    drone.spin = new Vec3d(0, 1, 0);
                    player[0] = trip.rider(drone);
                    aside[0] = new Vec3d(player[0].getX(), player[0].getY(), player[0].getZ())
                            .minus(drone.location.position());
                    trip.lift(drone);
                    // Debout sur l'engin, il l'a suivi.
                    player[0].teleportTo(trip.site.level, player[0].getX(), player[0].getY() + 320, player[0].getZ(),
                            0, 0);
                })
                .thenWaitUntil(() -> {
                    TestPlayers.drainStages(player[0], stages);
                    helper.assertTrue(stages.contains(SpaceNetwork.TRANSIT_START), "the veil has not begun");
                })
                // Le voile dure : l'engin se tourne d'un quart de tour avant que la copie n'ait lieu.
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    drone.location = new WorldPos(drone.location.dimension(), drone.location.position(), quarter);
                })
                .thenWaitUntil(trip::expectFlying)
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    Quat now = drone.location.orientation();
                    helper.assertTrue(same(now, quarter), "arrived turned as " + now);
                    VesselState.Flying state = (VesselState.Flying) trip.state();
                    helper.assertTrue(same(state.orientation(), quarter),
                            "the vessel says " + state.orientation());
                    helper.assertTrue(Math.abs(drone.spin.y() - 1) < 1e-6, "the spin was lost: " + drone.spin);
                    Vec3d seen = new Vec3d(player[0].getX(), player[0].getY(), player[0].getZ())
                            .minus(drone.location.position());
                    helper.assertTrue(player[0].level() == trip.zone && seen.minus(aside[0]).length() < 0.5,
                            "the rider is " + seen + " from the craft in " + player[0].level().dimension().location()
                            + ", not " + aside[0]);
                    trip.close();
                })
                .thenSucceed();
    }

    /** La note d'un passage reste écrite jusqu'à la sauvegarde des mondes ; un arrêt avant elle est résolu. */
    @GameTest(template = "empty", batch = "passageNote", timeoutTicks = 800)
    public static void aPassageNoteLivesUntilTheWorldsAreSaved(GameTestHelper helper) {
        Trip trip = new Trip(helper, 18);
        VesselState[] departure = new VesselState[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDrone.TYPE))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(trip.id), "no drone yet"))
                .thenExecute(() -> {
                    departure[0] = trip.state();
                    trip.lift(TestDrone.CRAFTS.get(trip.id));
                })
                .thenWaitUntil(trip::expectFlying)
                .thenExecute(() -> {
                    // Écrite, et connue de ce qui l'attend : mais ce véhicule n'est pas pour autant « en passage ».
                    helper.assertTrue(SpaceServer.get().passagePending(trip.id).isPresent(), "no note");
                    helper.assertTrue(SpaceServer.get().passageAwaitsSave(trip.id), "the note does not wait the save");
                    // Un arrêt brutal avant la sauvegarde : le véhicule dit « en vol », l'engin est resté au départ.
                    TestDrone drone = TestDrone.CRAFTS.get(trip.id);
                    drone.location = ((VesselState.Landed) departure[0]).at();
                    SpaceServer.get().restartPassages();
                })
                .thenWaitUntil(() -> helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty(),
                        "the note stayed"))
                .thenExecute(() -> {
                    trip.expectLanded();
                    helper.assertTrue(sameSurface(trip.state(), departure[0]), "state " + trip.state() + " not "
                            + departure[0]);
                    // Rendu à son monde : plus immobilisé par le passage (l'absence de joueur le retient autrement).
                    helper.assertTrue(!TestDrone.CRAFTS.get(trip.id).holds.contains(
                            new Id(EriniumSpace.ID, "passage")), "still held by the passage: "
                            + TestDrone.CRAFTS.get(trip.id).holds);
                    // Le même passage, cette fois sauvegardé : la note s'efface.
                    trip.lift(TestDrone.CRAFTS.get(trip.id));
                })
                .thenWaitUntil(trip::expectFlying)
                .thenExecute(() -> {
                    helper.assertTrue(SpaceServer.get().passageAwaitsSave(trip.id), "the note does not wait the save");
                    SpaceServer.get().saveWorlds();
                })
                .thenWaitUntil(() -> helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty()
                        && !SpaceServer.get().passageAwaitsSave(trip.id), "the note stayed after the save"))
                .thenExecute(() -> {
                    trip.expectFlying();
                    trip.close();
                })
                .thenSucceed();
    }

    /** Une charge qu'un mod laisse est détachée avant le départ, l'événement la dit, et elle ne bouge pas. */
    @GameTest(template = "empty", batch = "passageAttached", timeoutTicks = 800)
    public static void anAttachedCraftIsUndoneBeforeItLeaves(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 19);
        Consumer<VesselTowLoadEvent> left = event -> {
            if (event.vessel().id().equals(trip.id)) {
                event.setFollows(false);
            }
        };
        List<String> undocked = new ArrayList<>();
        Consumer<VesselUndockEvent> undock = event -> {
            if (event.vessel().id().equals(trip.id)) {
                undocked.add(event.link().socket());
            }
        };
        Assembly[] winch = new Assembly[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    trip.pilot(GameType.SURVIVAL);
                    Vec3d at = trip.site.at(4).position();
                    winch[0] = AxionApi.get().assemblies().spawn(trip.site.level,
                            new DefinitionRef(new ResourceLocation("axion", "example/winch_rope")),
                            new Vec3(at.x(), at.y(), at.z()), new Quaternionf());
                })
                .thenWaitUntil(() -> helper.assertTrue(winch[0].isValid() && winch[0].massProperties().isPresent(),
                        "the winch is not simulated yet"))
                .thenExecute(() -> {
                    var result = trip.assembly().attachments().attach("attelage", winch[0], "sortie_cable", "rope");
                    helper.assertTrue(result.attached(), "not attached: " + result);
                    helper.assertTrue(trip.body().links().size() == 1, "links " + trip.body().links());
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselUndockEvent.class, undock);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselTowLoadEvent.class, left);
                    trip.climbOut();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenIdle(5)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(undock);
                    MinecraftForge.EVENT_BUS.unregister(left);
                    helper.assertTrue(undocked.equals(List.of("attelage")), "undocked " + undocked);
                    helper.assertTrue(trip.assembly().attachments().list().isEmpty(), "still attached: "
                            + trip.assembly().attachments().list());
                    helper.assertTrue(winch[0].isValid() && winch[0].entity().level() == trip.site.level,
                            "the winch was taken along");
                    winch[0].entity().discard();
                    trip.close();
                })
                .thenSucceed();
    }

    /** Sans rien dire, la charge accrochée à un engin change de monde avec lui et reste accrochée. */
    @GameTest(template = "empty", batch = "passageLoad", timeoutTicks = 1200)
    public static void aLooseLoadPassesWithTheCraft(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 37);
        Assembly[] winch = new Assembly[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    Vec3d at = trip.site.at(4).position();
                    winch[0] = AxionApi.get().assemblies().spawn(trip.site.level,
                            new DefinitionRef(new ResourceLocation("axion", "example/winch_rope")),
                            new Vec3(at.x(), at.y(), at.z()), new Quaternionf());
                })
                .thenWaitUntil(() -> helper.assertTrue(winch[0].isValid() && winch[0].massProperties().isPresent(),
                        "the winch is not simulated yet"))
                .thenExecute(() -> {
                    var result = trip.assembly().attachments().attach("attelage", winch[0], "sortie_cable", "rope");
                    helper.assertTrue(result.attached(), "not attached: " + result);
                })
                .thenIdle(5)
                .thenExecute(() -> trip.vessels.fly(trip.id, Ref.body(HOME), new Vec3d(5000, 30_000, 0)))
                .thenWaitUntil(() -> {
                    trip.flyingWithBody();
                    helper.assertTrue(!SpaceServer.get().passageRunning(trip.id), "still passing");
                    Assembly load = AxionApi.get().assemblies().byId(winch[0].id())
                            .orElseThrow(() -> new GameTestAssertException("the winch is gone"));
                    helper.assertTrue(load.entity().level() == trip.zone, "the winch stayed in "
                            + load.entity().level().dimension().location());
                    helper.assertTrue(trip.assembly().attachments().list().size() == 1, "not tied: "
                            + trip.assembly().attachments().list());
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(trip.assembly().attachments().list().size() == 1, "the rope did not hold");
                    AxionApi.get().assemblies().byId(winch[0].id()).ifPresent(load -> load.entity().discard());
                    trip.close();
                })
                .thenSucceed();
    }

    /** Arrêté juste après la copie, l'engin retrouvé là d'où il partait reprend l'état d'avant, et son équipage. */
    @GameTest(template = "empty", batch = "passageCrash", timeoutTicks = 900)
    public static void aCraftFoundWhereItLeftFromGoesBackToItsFormerState(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 20);
        VesselState[] departure = new VesselState[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    trip.pilot(GameType.SURVIVAL);
                    departure[0] = trip.state();
                    trip.climbOut();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(SpaceServer.get().passageAwaitsSave(trip.id), "the note does not wait the save");
                    // Le monde de départ n'a pas été sauvegardé : au redémarrage, l'engin y est encore.
                    WorldPos home = trip.site.at(0);
                    trip.body().changeWorld(trip.site.level, new WorldPos(OVERWORLD,
                            home.position().plus(new Vec3d(0, 1, 0)), home.orientation())).orElseThrow();
                    SpaceServer.get().restartPassages();
                })
                .thenWaitUntil(() -> helper.assertTrue(SpaceServer.get().passagePending(trip.id).isEmpty(),
                        "the note stayed"))
                // Un engin que Minecraft cache le temps que son chunk voisin se charge n'est pas perdu : on attend qu'il se montre.
                .thenWaitUntil(trip::oneCopy)
                .thenExecute(() -> {
                    trip.expectLanded();
                    helper.assertTrue(sameSurface(trip.state(), departure[0]), "state " + trip.state());
                    trip.neverTwo();
                    trip.close();
                })
                .thenSucceed();
    }

    /**
     * Le même engin dans deux mondes, après un arrêt brutal entre la sauvegarde de l'un et celle de l'autre : celui où
     * le véhicule est reste le corps, l'autre est immobilisé et jamais retiré.
     */
    @GameTest(template = "empty", batch = "passageTwins", timeoutTicks = 900)
    public static void twinCraftsAreFrozenNeverRemoved(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 21);
        Entity[] twin = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRAFT))
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    trip.pilot(GameType.SURVIVAL);
                    trip.climbOut();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenWaitUntil(() -> trip.assembly())
                .thenExecute(() -> {
                    // Le monde de départ n'a pas été sauvegardé : l'engin y est encore, en plus de celui de l'arrivée.
                    net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
                    trip.assembly().entity().save(tag);
                    Vec3d home = trip.site.at(0).position();
                    twin[0] = EntityType.loadEntityRecursive(tag, trip.site.level, entity -> {
                        entity.moveTo(home.x(), home.y() + 1, home.z());
                        return entity;
                    });
                    helper.assertTrue(twin[0] != null, "no twin");
                    trip.site.level.addFreshEntity(twin[0]);
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(!twin[0].isRemoved() && trip.site.level.getEntity(twin[0].getUUID()) != null,
                            "the twin was removed");
                    // Immobilisé, pas seulement laissé : il pourrait sinon continuer de voler, de se charger, de partir.
                    helper.assertTrue(AxionApi.get().assemblies().byEntity(twin[0])
                            .map(craft -> craft.freezeCauses().contains("eriniumspace:duplicate")).orElse(false),
                            "the twin is not held: " + AxionApi.get().assemblies().byEntity(twin[0])
                                    .map(Assembly::freezeCauses));
                    trip.expectFlying();
                    helper.assertTrue(trip.body().location().dimension().equals(ZONE), "the body is the twin: "
                            + trip.body().location());
                    twin[0].discard();
                    trip.close();
                })
                .thenSucceed();
    }

    /** Une caisse n'a pas de commandes : son contact avec le sol se lit pourtant, et décollage et atterrissage suivent. */
    @GameTest(template = "empty", batch = "passageCrate", timeoutTicks = 1200)
    public static void aCraftThatIsNotAVehicleTakesOffAndLands(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Trip trip = new Trip(helper, 22);
        int[] takeoffs = new int[1];
        int[] landings = new int[1];
        Consumer<TakeoffEvent> takeoff = event -> {
            if (event.vessel().id().equals(trip.id)) {
                takeoffs[0]++;
            }
        };
        Consumer<LandingEvent> landing = event -> {
            if (event.vessel().id().equals(trip.id)) {
                landings[0]++;
            }
        };
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> trip.land(TestDeclarations.CRATE))
                .thenWaitUntil(() -> helper.assertTrue(trip.vessels.bodyOf(trip.id).isPresent(), "no crate yet"))
                .thenIdle(30)
                .thenExecute(() -> {
                    helper.assertTrue(trip.body().grounded(), "a crate on the floor is not on the ground, at "
                            + trip.body().location());
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TakeoffEvent.class, takeoff);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LandingEvent.class, landing);
                    WorldPos at = trip.body().location();
                    trip.body().moveTo(new WorldPos(at.dimension(), at.position().plus(new Vec3d(0, 14, 0)),
                            at.orientation()), false);
                })
                .thenWaitUntil(() -> helper.assertTrue(takeoffs[0] == 1, takeoffs[0] + " takeoffs, grounded "
                        + trip.body().grounded() + " at " + trip.body().location().position().y()))
                .thenExecute(() -> {
                    helper.assertTrue(!trip.body().grounded(), "a crate in the air is on the ground");
                    // Reposé sur son sol : AxionEngine ne le laisse pas retomber de lui-même dans cet essai.
                    WorldPos at = trip.body().location();
                    trip.body().moveTo(new WorldPos(at.dimension(), at.position().plus(new Vec3d(0, -14, 0)),
                            at.orientation()), false);
                })
                .thenWaitUntil(() -> helper.assertTrue(landings[0] == 1, landings[0] + " landings, grounded "
                        + trip.body().grounded() + " at " + trip.body().location().position().y()))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(takeoff);
                    MinecraftForge.EVENT_BUS.unregister(landing);
                    helper.assertTrue(takeoffs[0] == 1 && landings[0] == 1, takeoffs[0] + " takeoffs, " + landings[0]
                            + " landings");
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
                .thenWaitUntil(trip::loaded)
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

    /** Vrai si les deux états posent le véhicule sur la même surface : où, dedans, suit l'engin et change à son gré. */
    private static boolean sameSurface(VesselState now, VesselState before) {
        return now instanceof VesselState.Landed a && before instanceof VesselState.Landed b
                && a.body().equals(b.body()) && a.surface().equals(b.surface());
    }

    /** Vrai si ces deux quaternions sont la même rotation (le signe n'y change rien). */
    private static boolean same(Quat a, Quat b) {
        return Math.abs(Math.abs(a.x() * b.x() + a.y() * b.y() + a.z() * b.z() + a.w() * b.w()) - 1) < 1e-6;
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
        private final Chunks.Await zoneWait;
        /** Les chunks de la première case de la zone de vol, où arrive un engin qui sort, tenus pour l'essai. */
        private final List<net.minecraft.world.level.ChunkPos> zoneChunks = new ArrayList<>();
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
            this.zoneWait = new Chunks.Await(helper);
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    if (zone.setChunkForced(x, z, true)) {
                        zoneChunks.add(new net.minecraft.world.level.ChunkPos(x, z));
                    }
                }
            }
            // Un essai tombé ne laisse rien au suivant.
            vessels.all().stream().filter(v -> v.state() instanceof VesselState.Flying)
                    .map(fr.eriniumgroup.space.api.vessels.Vessel::id).toList().forEach(vessels::remove);
            List.copyOf(zone.players()).forEach(player -> {
                player.stopRiding();
                player.server.getPlayerList().remove(player);
            });
        }

        /**
         * Attend en temps réel le site, et les chunks où un engin qui sort arrive : au démarrage à froid d'un serveur
         * ils se chargent des secondes après leur demande, quel que soit le nombre de ticks que l'essai compte.
         */
        void loaded() {
            site.loaded();
            zoneWait.until(zone, java.util.List.of(new net.minecraft.core.BlockPos(8, 128, 8)));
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

        /** Le plus d'engins vus à la fois pour ce véhicule : plus de un, c'est un doublon, quel que soit le moment. */
        int mostCopies;

        /**
         * Attend que l'engin de ce véhicule se montre, une seule fois : un engin que Minecraft cache le temps qu'un chunk
         * voisin se charge (il a franchi un bord de chunk) n'est ni perdu ni doublé, il revient avec le chunk ; deux
         * engins ne seraient jamais autre chose qu'un doublon.
         */
        void oneCopy() {
            helper.assertTrue(copies() == 1, copies() + " craft for this vessel: " + census());
        }

        /** Jamais deux engins pour ce véhicule, à aucun des moments où on l'a compté. */
        void neverTwo() {
            helper.assertTrue(copies() == 1 && mostCopies <= 1, "duplicate: " + mostCopies
                    + " craft at once for this vessel: " + census());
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
            mostCopies = Math.max(mostCopies, found);
            return found;
        }

        /** Où en est l'engin de ce véhicule, monde par monde : pour comprendre un décompte qui ne tombe pas juste. */
        String census() {
            StringBuilder text = new StringBuilder("vessel ").append(id);
            PilotableBody body = vessels.bodyOf(id).filter(PilotableBody.class::isInstance)
                    .map(PilotableBody.class::cast).orElse(null);
            if (body == null) {
                return text.append(", no body").toString();
            }
            UUID craft = body.key().orElse(null);
            WorldPos at = body.location();
            text.append(", craft ").append(craft).append(" at ").append(at.dimension()).append(' ').append(at.position())
                    .append(", valid ").append(AxionApi.get().assemblies().byId(craft).isPresent());
            for (ServerLevel level : helper.getLevel().getServer().getAllLevels()) {
                Entity entity = level.getEntity(craft);
                net.minecraft.core.BlockPos block = net.minecraft.core.BlockPos.containing(at.position().x(),
                        at.position().y(), at.position().z());
                text.append(" | ").append(level.dimension().location()).append(": ")
                        .append(entity == null ? "no entity" : "entity removed=" + entity.isRemoved() + "/"
                                + entity.getRemovalReason() + " at " + entity.blockPosition())
                        .append(", listed ").append(AxionApi.get().assemblies().all(level).stream()
                                .filter(a -> a.id().equals(craft)).count());
                if (level == zone) {
                    text.append(", chunk loaded ").append(level.hasChunkAt(block)).append(", entities loaded ")
                            .append(level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(block)))
                            .append(", ticking ").append(level.isPositionEntityTicking(block));
                }
            }
            return text.toString();
        }

        /** Une ligne par tick : où en sont l'engin et son pilote, pour voir le moment où quelque chose se perd. */
        String sample(ServerPlayer pilot) {
            PilotableBody body = vessels.bodyOf(id).filter(PilotableBody.class::isInstance)
                    .map(PilotableBody.class::cast).orElse(null);
            if (body == null) {
                return "no body";
            }
            WorldPos at = body.location();
            net.minecraft.core.BlockPos block = net.minecraft.core.BlockPos.containing(at.position().x(),
                    at.position().y(), at.position().z());
            return "t" + helper.getLevel().getServer().getTickCount() + " copies " + copies() + " x " + at.position().x()
                    + " in chunk " + (block.getX() >> 4) + " loaded/entities/ticking "
                    + zone.hasChunkAt(block) + "/" + zone.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(block))
                    + "/" + zone.isPositionEntityTicking(block) + ", pilot at x " + pilot.getX() + " in "
                    + pilot.level().dimension().location() + " ticking " + zone.isPositionEntityTicking(pilot.blockPosition());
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

        /** L'entité de l'engin d'un véhicule de cet essai, pour reconnaître ses passages. */
        @javax.annotation.Nullable
        UUID entityOf(UUID vessel) {
            return vessels.bodyOf(vessel).flatMap(VesselBody::key)
                    .flatMap(key -> AxionApi.get().assemblies().byId(key)).map(found -> found.entity().getUUID())
                    .orElse(null);
        }

        /** Au-dessus de l'altitude de sortie, en montant vite : ce qui est debout dessus doit le suivre (D9, corrigée par AxionEngine). */
        void climbOut() {
            PilotableBody body = body();
            WorldPos at = body.location();
            body.moveTo(new WorldPos(at.dimension(),
                    new Vec3d(at.position().x(), 510, at.position().z()), at.orientation()), false);
            body.setMotion(new Vec3d(0, 30, 0), Vec3d.ZERO);
        }

        /** Un joueur à côté de ce corps de mod, qui le porte. */
        ServerPlayer rider(TestDrone drone) {
            ServerPlayer player = TestPlayers.connected(helper);
            players.add(player);
            player.setGameMode(GameType.SURVIVAL);
            beside(player);
            drone.riding.add(player);
            return player;
        }

        /** Un corps de mod au-dessus de l'altitude de sortie. */
        void lift(TestDrone drone) {
            drone.location = new WorldPos(drone.location.dimension(),
                    drone.location.position().plus(new Vec3d(0, 320, 0)), drone.location.orientation());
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
            zoneChunks.forEach(chunk -> zone.setChunkForced(chunk.x, chunk.z, false));
            zoneChunks.clear();
        }
    }
}
