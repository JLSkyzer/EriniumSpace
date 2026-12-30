package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.VesselDockEvent;
import fr.eriniumgroup.space.api.event.VesselEvent;
import fr.eriniumgroup.space.api.event.VesselLinkEvent;
import fr.eriniumgroup.space.api.event.VesselUndockEvent;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.EnergyReading;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.bridge.axion.LinkProbe;
import fr.eriniumgroup.space.bridge.axion.LinkRules;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import net.minecraft.commands.CommandSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * L'amarrage des véhicules par leurs corps : un treuil d'AxionEngine et un buggy, et ce que le moteur en dit aux mods et aux
 * administrateurs. Les corps sont ceux d'AxionEngine ; la branche sans AxionEngine affirme qu'on ne lève rien.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DockingGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    static final String HITCH = "attelage";
    static final String CABLE = "sortie_cable";

    @GameTest(template = "empty", batch = "docking", timeoutTicks = 800)
    public static void aWinchAndABuggyDock(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 0);
        List<String> asked = new ArrayList<>();
        UUID[] id = new UUID[2];
        Consumer<VesselDockEvent> seen = own(id, event -> asked.add(event.vessel().id() + "." + event.socket() + ">"
                + event.other().id() + "." + event.otherSocket() + " by " + event.by().isPresent()));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    listen(VesselDockEvent.class, seen);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    DockResult result = yard.vessels.dock(id[0], HITCH, id[1], CABLE);
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    helper.assertTrue(DockResult.DOCKED.equals(result), "docked: " + result);
                    helper.assertTrue(asked.equals(List.of(id[0] + "." + HITCH + ">" + id[1] + "." + CABLE
                            + " by false")), "the mods were told " + asked);
                    List<BodyLink> buggy = yard.vessels.links(id[0]);
                    List<BodyLink> winch = yard.vessels.links(id[1]);
                    helper.assertTrue(buggy.size() == 1 && buggy.get(0).socket().equals(HITCH)
                            && buggy.get(0).otherVessel().equals(Optional.of(id[1]))
                            && buggy.get(0).otherSocket().equals(CABLE), "links of the buggy " + buggy);
                    helper.assertTrue(winch.size() == 1 && winch.get(0).socket().equals(CABLE)
                            && winch.get(0).otherVessel().equals(Optional.of(id[0]))
                            && winch.get(0).otherSocket().equals(HITCH), "links of the winch " + winch);
                    Assembly craft = yard.assembly(id[0]);
                    helper.assertTrue(craft.attachments().list().size() == 1, "AxionEngine does not hold the link");
                    yard.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "docking", timeoutTicks = 800)
    public static void undockingFreesBothSidesAndSaysSo(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 1);
        List<String> undocked = new ArrayList<>();
        UUID[] id = new UUID[2];
        Consumer<VesselUndockEvent> seen = own(id, event -> undocked.add(event.vessel().id() + "." + event.link().socket()
                + ">" + event.link().otherVessel().orElse(null) + " by " + event.by().isPresent()));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    listen(VesselUndockEvent.class, seen);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    helper.assertTrue(DockResult.DOCKED.equals(yard.vessels.dock(id[0], HITCH, id[1], CABLE)), "docked");
                    // Une prise libre ou inconnue ne tient rien.
                    helper.assertTrue(!yard.vessels.undock(id[0], "nothing"), "a socket that does not exist was freed");
                    // L'autre côté peut défaire aussi : c'est une seule attache.
                    helper.assertTrue(yard.vessels.undock(id[1], CABLE), "the winch could not let go");
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    helper.assertTrue(undocked.equals(List.of(id[1] + "." + CABLE + ">" + id[0] + " by false")),
                            "the mods were told " + undocked);
                    helper.assertTrue(yard.vessels.links(id[0]).isEmpty() && yard.vessels.links(id[1]).isEmpty(),
                            "still linked: " + yard.vessels.links(id[0]) + " " + yard.vessels.links(id[1]));
                    helper.assertTrue(yard.assembly(id[0]).attachments().list().isEmpty(),
                            "AxionEngine still holds the link");
                    helper.assertTrue(!yard.vessels.undock(id[1], CABLE), "freed twice");
                    yard.close();
                })
                .thenSucceed();
    }

    /** Chaque refus de l'amarrage, avec ce qu'il laisse : aucune attache, et des véhicules intacts. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 900)
    public static void everyRefusalLeavesBothVesselsAlone(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 2);
        UUID[] id = new UUID[4];
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    id[2] = yard.land(TestDeclarations.WINCH, 8);
                    // Un véhicule sans corps : son type ne nomme aucune definition.
                    id[3] = yard.land(TestDeclarations.NO_CRAFT, 12);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1], id[2]))
                .thenExecute(() -> {
                    VesselService vessels = yard.vessels;
                    helper.assertTrue(DockResult.UNKNOWN_SOCKET.equals(vessels.dock(id[0], "nothing", id[1], CABLE)),
                            "unknown socket of the first: " + vessels.dock(id[0], "nothing", id[1], CABLE));
                    helper.assertTrue(DockResult.UNKNOWN_SOCKET.equals(vessels.dock(id[0], HITCH, id[1], "nothing")),
                            "unknown socket of the other");
                    helper.assertTrue(DockResult.NO_BODY.equals(vessels.dock(id[0], HITCH, id[3], CABLE)),
                            "the other has no body");
                    helper.assertTrue(DockResult.NO_BODY.equals(vessels.dock(id[3], HITCH, id[0], CABLE)),
                            "the first has no body");
                    helper.assertTrue(DockResult.UNREACHABLE.equals(vessels.dock(id[0], HITCH, id[0], HITCH)),
                            "a craft docked to itself");
                    helper.assertTrue(vessels.links(id[0]).isEmpty() && vessels.links(id[1]).isEmpty(),
                            "a refusal left a link");
                    helper.assertTrue(DockResult.DOCKED.equals(vessels.dock(id[0], HITCH, id[1], CABLE)), "docked");
                    // La prise du buggy est prise.
                    helper.assertTrue(DockResult.SOCKET_BUSY.equals(vessels.dock(id[0], HITCH, id[2], CABLE)),
                            "a busy socket: " + vessels.dock(id[0], HITCH, id[2], CABLE));
                    helper.assertTrue(vessels.links(id[0]).size() == 1 && vessels.links(id[2]).isEmpty(),
                            "the busy socket changed hands");
                    for (UUID each : List.of(id[0], id[1], id[2])) {
                        helper.assertTrue(vessels.get(each).isPresent() && !vessels.get(each).get().wrecked(),
                                "a refusal harmed " + each);
                    }
                    yard.close();
                })
                .thenSucceed();
    }

    /** Un mod annule l'événement : rien n'est amarré, et le refus est {@code REFUSED}. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 800)
    public static void aModCancellingTheEventKeepsThemApart(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 3);
        int[] asked = new int[1];
        UUID[] id = new UUID[2];
        Consumer<VesselDockEvent> veto = own(id, event -> {
            asked[0]++;
            event.setCanceled(true);
        });
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    listen(VesselDockEvent.class, veto);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    DockResult result = yard.vessels.dock(id[0], HITCH, id[1], CABLE);
                    MinecraftForge.EVENT_BUS.unregister(veto);
                    helper.assertTrue(DockResult.REFUSED.equals(result) && asked[0] == 1, "got " + result + " after "
                            + asked[0] + " question(s)");
                    helper.assertTrue(yard.vessels.links(id[0]).isEmpty()
                            && yard.assembly(id[0]).attachments().list().isEmpty(), "a refused dock holds");
                    yard.close();
                })
                .thenSucceed();
    }

    /** Un mod cancels the undocking: the link stays. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 800)
    public static void aModCancellingTheUndockingKeepsTheLink(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 4);
        UUID[] id = new UUID[2];
        Consumer<VesselUndockEvent> veto = own(id, event -> event.setCanceled(true));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    helper.assertTrue(DockResult.DOCKED.equals(yard.vessels.dock(id[0], HITCH, id[1], CABLE)), "docked");
                    listen(VesselUndockEvent.class, veto);
                    boolean freed = yard.vessels.undock(id[0], HITCH);
                    MinecraftForge.EVENT_BUS.unregister(veto);
                    helper.assertTrue(!freed && yard.vessels.links(id[0]).size() == 1, "a vetoed undock was done");
                    helper.assertTrue(yard.vessels.undock(id[0], HITCH), "the veto stayed");
                    yard.close();
                })
                .thenSucceed();
    }

    /** Aucune demande d'un joueur n'amarre ni ne défait le véhicule d'un autre ; un propriétaire des deux le peut. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 900)
    public static void aPlayerCannotDockOrUndockWhatHeDoesNotCommand(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 5);
        ServerPlayer[] player = new ServerPlayer[2];
        UUID[] id = new UUID[2];
        List<Boolean> by = new ArrayList<>();
        Consumer<VesselDockEvent> seen = own(id, event -> by.add(event.by().isPresent()));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    player[0] = TestPlayers.connected(helper);
                    player[1] = TestPlayers.connected(helper);
                    yard.players(player);
                    yard.vessels.transfer(id[0], Owner.player(player[0].getUUID()));
                    yard.vessels.transfer(id[1], Owner.player(player[1].getUUID()));
                    listen(VesselDockEvent.class, seen);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    // Il commande le buggy, pas le treuil de l'autre.
                    denied(helper, () -> yard.vessels.dock(player[0], id[0], HITCH, id[1], CABLE));
                    // Ni l'un ni l'autre.
                    denied(helper, () -> yard.vessels.dock(player[0], id[1], CABLE, id[0], HITCH));
                    helper.assertTrue(by.isEmpty(), "the mods were asked about a request that is not allowed");
                    helper.assertTrue(yard.vessels.links(id[0]).isEmpty(), "a refused request docked");
                    yard.vessels.transfer(id[1], Owner.player(player[0].getUUID()));
                    DockResult result = yard.vessels.dock(player[0], id[0], HITCH, id[1], CABLE);
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    helper.assertTrue(DockResult.DOCKED.equals(result) && by.equals(List.of(true)), "owner of both: "
                            + result + ", asked by player " + by);
                    // Un autre joueur ne défait rien.
                    denied(helper, () -> yard.vessels.undock(player[1], id[0], HITCH));
                    helper.assertTrue(yard.vessels.links(id[0]).size() == 1, "somebody else undocked");
                    helper.assertTrue(yard.vessels.undock(player[0], id[0], HITCH), "the owner could not undock");
                    yard.close();
                })
                .thenSucceed();
    }

    /** Un corps de mod s'amarre au corps d'AxionEngine par sa clé, dans les deux sens. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 900)
    public static void aModBodyDocksWithTheEngineBodyThroughItsKey(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 6);
        UUID[] id = new UUID[3];
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    id[2] = yard.land(TestDrone.TYPE, 8);
                })
                .thenWaitUntil(() -> {
                    yard.simulated(id[0], id[1]);
                    helper.assertTrue(TestDrone.CRAFTS.containsKey(id[2]), "no drone yet");
                })
                .thenExecute(() -> {
                    // Un corps de mod qui n'est pas celui du treuil, mais qui le désigne par sa clé.
                    UUID winch = yard.key(id[1]);
                    VesselBody stand = new Stand(winch, yard.vessels.bodyOf(id[1]).orElseThrow().location());
                    PilotableBody buggy = yard.pilotable(id[0]);
                    DockResult result = buggy.dock(HITCH, stand, CABLE);
                    helper.assertTrue(DockResult.DOCKED.equals(result), "buggy to a stand-in: " + result);
                    helper.assertTrue(yard.assembly(id[1]).attachments().list().size() == 1, "AxionEngine has no link");
                    helper.assertTrue(buggy.undock(HITCH), "not undone");
                    // L'autre sens : le drone, corps de mod, amarré par le service au corps d'AxionEngine.
                    DockResult drone = yard.vessels.dock(id[2], "hook", id[0], HITCH);
                    helper.assertTrue(DockResult.DOCKED.equals(drone), "drone to buggy: " + drone);
                    List<BodyLink> links = yard.vessels.links(id[2]);
                    helper.assertTrue(links.size() == 1 && links.get(0).otherVessel().equals(Optional.of(id[0])),
                            "the link does not name the other vessel: " + links);
                    helper.assertTrue(TestDrone.CRAFTS.get(id[2]).docked.contains("dock hook"), "the drone was not asked");
                    helper.assertTrue(yard.vessels.undock(id[2], "hook"), "the drone could not undock");
                    yard.close();
                })
                .thenSucceed();
    }

    /** Le buggy dit ses deux réserves ; un treuil et un corps de mod n'en disent aucune ; on les remplit et les lit. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 800)
    public static void energyIsReadAndOnlyWhereThereIsSome(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 7);
        UUID[] id = new UUID[3];
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    id[2] = yard.land(TestDrone.TYPE, 8);
                })
                .thenWaitUntil(() -> {
                    yard.simulated(id[0], id[1]);
                    helper.assertTrue(TestDrone.CRAFTS.containsKey(id[2]), "no drone yet");
                })
                .thenExecute(() -> {
                    List<EnergyReading.Store> stores = yard.pilotable(id[0]).energy().orElseThrow().stores();
                    helper.assertTrue(stores.size() == 2, "reserves " + describe(stores));
                    EnergyReading.Store fuel = stores.stream().filter(one -> one.capacity() == 20).findFirst()
                            .orElseThrow(() -> new net.minecraft.gametest.framework.GameTestAssertException(
                                    "no reserve of 20: " + describe(stores)));
                    EnergyReading.Store battery = stores.stream().filter(one -> one.capacity() == 1).findFirst()
                            .orElseThrow(() -> new net.minecraft.gametest.framework.GameTestAssertException(
                                    "no reserve of 1: " + describe(stores)));
                    helper.assertTrue(!fuel.name().equals(battery.name()), "two reserves with one name");
                    helper.assertTrue(yard.pilotable(id[0]).setEnergy(fuel.name(), 7), "no such reserve");
                    helper.assertTrue(yard.pilotable(id[0]).energy().orElseThrow().stores().stream()
                            .anyMatch(one -> one.name().equals(fuel.name()) && Math.abs(one.amount() - 7) < 1e-6),
                            "7 was not read back: " + describe(yard.pilotable(id[0]).energy().orElseThrow().stores()));
                    helper.assertTrue(yard.pilotable(id[1]).energy().isEmpty(), "a winch has no energy");
                    helper.assertTrue(yard.pilotable(id[2]).energy().isEmpty(), "a mod body that says nothing has none");
                    yard.close();
                })
                .thenSucceed();
    }

    /** Un engin et un véhicule sans corps, ou le véhicule dans un autre monde que l'autre : refus, sans lever. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 800)
    public static void anotherWorldIsUnreachable(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 8);
        List<String> asked = new ArrayList<>();
        UUID[] id = new UUID[2];
        Consumer<VesselDockEvent> seen = own(id, event -> asked.add("asked"));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDrone.TYPE, 4);
                })
                .thenWaitUntil(() -> {
                    yard.simulated(id[0]);
                    helper.assertTrue(TestDrone.CRAFTS.containsKey(id[1]), "no drone yet");
                })
                .thenExecute(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(id[1]);
                    drone.location = new WorldPos(Id.parse("eriniumspace:test_zone"), drone.location.position(),
                            drone.location.orientation());
                    listen(VesselDockEvent.class, seen);
                    DockResult result = yard.vessels.dock(id[0], HITCH, id[1], "hook");
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    helper.assertTrue(DockResult.UNREACHABLE.equals(result), "two worlds: " + result);
                    helper.assertTrue(asked.isEmpty(), "the mods were asked about what cannot be done");
                    helper.assertTrue(drone.docked.isEmpty(), "the drone was asked");
                    yard.close();
                })
                .thenSucceed();
    }

    /** Sans AxionEngine, ou quand le corps manque : {@code NO_BODY}, jamais d'exception, rien n'est changé. */
    @GameTest(template = "empty", batch = "dockingOff", timeoutTicks = 400)
    public static void withoutAxionEngineEverythingIsNoBody(GameTestHelper helper) {
        if (AxionBridge.ready()) {
            helper.succeed();
            return;
        }
        Yard yard = new Yard(helper, 9);
        UUID[] id = new UUID[2];
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(yard.vessels.bodyOf(id[0]).isEmpty(), "a body without AxionEngine");
                    helper.assertTrue(DockResult.NO_BODY.equals(yard.vessels.dock(id[0], HITCH, id[1], CABLE)),
                            "dock: " + yard.vessels.dock(id[0], HITCH, id[1], CABLE));
                    helper.assertTrue(!yard.vessels.undock(id[0], HITCH), "undock");
                    helper.assertTrue(yard.vessels.links(id[0]).isEmpty(), "links");
                    helper.assertTrue(yard.vessels.get(id[0]).isPresent() && yard.vessels.get(id[1]).isPresent(),
                            "a vessel was lost");
                    yard.close();
                })
                .thenSucceed();
    }

    /**
     * Ce qu'AxionEngine défait de lui-même est dit aux mods, des deux côtés ; ce que le service défait ou fait lui-même
     * ne l'est pas, puisque l'appelant le sait.
     */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 900)
    public static void whatTheEngineBreaksIsToldAndWhatWeDoIsNot(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 12);
        List<String> broken = new ArrayList<>();
        UUID[] id = new UUID[2];
        Consumer<VesselLinkEvent.Broken> seen = own(id, event -> broken.add(event.vessel().id() + "." + event.link().socket()
                + ">" + event.link().otherVessel().orElse(null) + " " + event.cause()));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    listen(VesselLinkEvent.Broken.class, seen);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    helper.assertTrue(DockResult.DOCKED.equals(yard.vessels.dock(id[0], HITCH, id[1], CABLE)), "docked");
                    helper.assertTrue(yard.vessels.undock(id[0], HITCH), "undocked");
                    helper.assertTrue(DockResult.DOCKED.equals(yard.vessels.dock(id[0], HITCH, id[1], CABLE)), "again");
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(broken.isEmpty(), "the service was told of what it did itself: " + broken);
                    // AxionEngine défait, comme le fait un geste du joueur ou une traction trop forte.
                    helper.assertTrue(yard.assembly(id[0]).attachments().detach(HITCH), "not detached");
                })
                .thenWaitUntil(() -> helper.assertTrue(broken.size() == 2, "told of " + broken))
                .thenExecute(() -> {
                    helper.assertTrue(broken.contains(id[0] + "." + HITCH + ">" + id[1] + " detached")
                            && broken.contains(id[1] + "." + CABLE + ">" + id[0] + " detached"), "told of " + broken);
                    helper.assertTrue(yard.vessels.links(id[0]).isEmpty() && yard.vessels.links(id[1]).isEmpty(),
                            "still linked");
                    helper.assertTrue(DockResult.DOCKED.equals(yard.vessels.dock(id[0], HITCH, id[1], CABLE)), "third");
                    broken.clear();
                    // Le véhicule d'en face est retiré : celui qui reste l'apprend.
                    yard.vessels.remove(id[1]);
                })
                .thenWaitUntil(() -> helper.assertTrue(broken.contains(id[0] + "." + HITCH + ">" + id[1] + " removed"),
                        "the survivor was not told: " + broken))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    helper.assertTrue(yard.vessels.links(id[0]).isEmpty(), "the survivor holds a link to nothing: "
                            + yard.vessels.links(id[0]));
                    yard.close();
                })
                .thenSucceed();
    }

    /** Les corps rechargés retrouvent leur amarrage : la liste le dit, et les mods apprennent qu'il est rétabli. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 1200)
    public static void aPairIsFoundDockedAfterItsChunksReload(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 13);
        List<String> restored = new ArrayList<>();
        UUID[] id = new UUID[2];
        Consumer<VesselLinkEvent.Restored> seen = own(id, event -> restored.add(event.vessel().id() + "."
                + event.link().socket() + ">" + event.link().otherVessel().orElse(null)));
        List<String> broken = new ArrayList<>();
        Consumer<VesselLinkEvent.Broken> lost = own(id, event -> broken.add(event.vessel().id() + " " + event.cause()));
        UUID[] key = new UUID[2];
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    helper.assertTrue(DockResult.DOCKED.equals(yard.vessels.dock(id[0], HITCH, id[1], CABLE)), "docked");
                    key[0] = yard.key(id[0]);
                    key[1] = yard.key(id[1]);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    listen(VesselLinkEvent.Restored.class, seen);
                    listen(VesselLinkEvent.Broken.class, lost);
                    yard.site.unforce();
                })
                .thenWaitUntil(() -> helper.assertTrue(AxionApi.get().assemblies().byId(key[0]).isEmpty()
                        && AxionApi.get().assemblies().byId(key[1]).isEmpty(), "still loaded"))
                .thenIdle(60)
                .thenExecute(() -> {
                    helper.assertTrue(yard.vessels.get(id[0]).isPresent() && yard.vessels.get(id[1]).isPresent(),
                            "a vessel was lost with its chunks");
                    yard.site.force();
                })
                .thenWaitUntil(() -> {
                    yard.loaded();
                    yard.simulated(id[0], id[1]);
                })
                .thenWaitUntil(() -> helper.assertTrue(restored.size() == 2, "told of " + restored + " after the reload; "
                        + "axion " + yard.assembly(id[0]).attachments().list() + " links " + yard.vessels.links(id[0])
                        + " / " + yard.vessels.links(id[1])))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    MinecraftForge.EVENT_BUS.unregister(lost);
                    helper.assertTrue(restored.contains(id[0] + "." + HITCH + ">" + id[1])
                            && restored.contains(id[1] + "." + CABLE + ">" + id[0]), "told of " + restored);
                    helper.assertTrue(broken.isEmpty(), "a reload was told as a break: " + broken);
                    helper.assertTrue(yard.vessels.links(id[0]).size() == 1 && yard.vessels.links(id[1]).size() == 1,
                            "links after the reload: " + yard.vessels.links(id[0]));
                    helper.assertTrue(yard.vessels.undock(id[0], HITCH), "it does not undock after a reload");
                    yard.close();
                })
                .thenSucceed();
    }

    /**
     * Deux véhicules amarrés en vol ne font qu'un : le recentrage les déplace ensemble, et celui qui est debout sur l'un
     * des deux est emmené avec lui, pas laissé à l'ancienne place.
     */
    @GameTest(template = "empty", batch = "dockingFlight", timeoutTicks = 1200)
    public static void dockedVesselsRecentreTogetherWithWhoStandsOnThem(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 6);
        UUID buggy = sky.craft(TestDeclarations.CRAFT);
        UUID winch = sky.craft(TestDeclarations.WINCH);
        ArmorStand[] standing = new ArmorStand[1];
        Vec3d[] apart = new Vec3d[1];
        helper.startSequence()
                .thenExecute(() -> {
                    Settings.hold(SpaceConfig.RECENTER_RADIUS, 200d);
                    sky.fly(buggy, sky.offset(0));
                    sky.fly(winch, sky.offset(6));
                })
                .thenWaitUntil(() -> {
                    sky.force(winch);
                    sky.ready(buggy);
                    helper.assertTrue(sky.vessels.bodyOf(winch).isPresent(), "no body for the winch yet");
                })
                // Quelqu'un aux commandes : sans personne, un engin attend et ne vole pas, et le saut le perdrait.
                .thenExecute(() -> sky.pilot(buggy, GameType.CREATIVE))
                .thenIdle(10)
                .thenExecute(() -> {
                    DockResult result = sky.vessels.dock(buggy, HITCH, winch, CABLE);
                    helper.assertTrue(DockResult.DOCKED.equals(result), "docked in flight: " + result);
                    Vec3d at = held(helper, sky, winch, "winch").location().position();
                    ArmorStand stand = EntityType.ARMOR_STAND.create(sky.level);
                    stand.setPos(at.x(), at.y() + 2, at.z());
                    sky.level.addFreshEntity(stand);
                    standing[0] = stand;
                })
                .thenWaitUntil(() -> helper.assertTrue(held(helper, sky, winch, "winch").carried().contains(standing[0]),
                        "nothing stands on the winch: " + standing[0].position() + " over " + held(helper, sky, winch, "winch").location().position()))
                .thenExecute(() -> {
                    apart[0] = held(helper, sky, winch, "winch").location().position().minus(held(helper, sky, buggy, "buggy").location().position());
                    WorldPos now = held(helper, sky, buggy, "buggy").location();
                    held(helper, sky, buggy, "buggy").moveTo(new WorldPos(now.dimension(), now.position().plus(new Vec3d(300, 0, 0)),
                            now.orientation()), false);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(held(helper, sky, buggy, "buggy").location().position().minus(sky.origin(buggy)).length() < 200, "the buggy is still "
                            + held(helper, sky, buggy, "buggy").location().position().minus(sky.origin(buggy)).length() + " blocks from the origin");
                    helper.assertTrue(held(helper, sky, winch, "winch").location().position().minus(sky.origin(winch)).length() < 200, "the winch was left at "
                            + held(helper, sky, winch, "winch").location().position().minus(sky.origin(winch)).length() + " blocks from the origin");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    Vec3d now = held(helper, sky, winch, "winch").location().position().minus(held(helper, sky, buggy, "buggy").location().position());
                    helper.assertTrue(now.minus(apart[0]).length() < 2, "the pair came apart: " + apart[0] + " then " + now);
                    helper.assertTrue(standing[0].position().distanceTo(FlightGameTests.Sky.vec(held(helper, sky, winch, "winch").location().position())) < 8,
                            "the one standing on the winch was left at " + standing[0].position() + " for "
                                    + held(helper, sky, winch, "winch").location().position());
                    helper.assertTrue(sky.vessels.links(buggy).size() == 1, "the link did not survive the move");
                    standing[0].discard();
                    Settings.release(SpaceConfig.RECENTER_RADIUS);
                    sky.vessels.undock(buggy, HITCH);
                    sky.close();
                })
                .thenSucceed();
    }

    // Relecture de la tâche 8 : les défauts de l'amarrage

    /**
     * Un mod qui défait l'amarrage dans son écouteur de « rétabli » modifie ce que la lecture parcourt : toute la lecture
     * continue, les autres véhicules l'apprennent au même passage.
     */
    @GameTest(template = "empty", batch = "dockingWatch", timeoutTicks = 900)
    public static void aModUndockingInItsRestoredListenerDoesNotCutTheReadingShort(GameTestHelper helper) {
        Yard yard = new Yard(helper, 14);
        UUID[] id = new UUID[6];
        List<String> told = new ArrayList<>();
        List<Integer> ticks = new ArrayList<>();
        Consumer<VesselLinkEvent.Restored> seen = own(id, event -> {
            told.add(event.vessel().id() + "." + event.link().socket());
            ticks.add(helper.getLevel().getServer().getTickCount());
            // Le mod défait ce qu'on lui dit rétabli.
            yard.vessels.undock(event.vessel().id(), event.link().socket());
        });
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    for (int i = 0; i < id.length; i++) {
                        id[i] = yard.land(TestDrone.TYPE, 4 * i);
                    }
                })
                .thenWaitUntil(() -> {
                    for (UUID each : id) {
                        helper.assertTrue(TestDrone.CRAFTS.containsKey(each), "no drone yet");
                    }
                })
                .thenExecute(() -> {
                    listen(VesselLinkEvent.Restored.class, seen);
                    // Trois paires dont le service n'a rien vu : la prochaine lecture les trouve toutes.
                    for (int i = 0; i < id.length; i += 2) {
                        TestDrone one = TestDrone.CRAFTS.get(id[i]);
                        TestDrone two = TestDrone.CRAFTS.get(id[i + 1]);
                        one.links.add(BodyLink.builder("winch").otherVessel(id[i + 1]).otherBody(UUID.randomUUID())
                                .otherSocket("hook").build());
                        two.links.add(BodyLink.builder("hook").otherVessel(id[i]).otherBody(UUID.randomUUID())
                                .otherSocket("winch").build());
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(told.size() >= 6, "told of " + told + " at ticks " + ticks))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    helper.assertTrue(new java.util.HashSet<>(ticks).size() == 1, "the reading was cut short: told of "
                            + told + " at ticks " + ticks);
                    yard.close();
                })
                .thenSucceed();
    }

    /** Un corps qui ne sait pas dire ses attaches n'en a pas moins les siennes : le dire rétabli ensuite serait faux. */
    @GameTest(template = "empty", batch = "dockingWatchFailing", timeoutTicks = 900)
    public static void aBodyThatCannotReadItsLinksIsNotTakenForUndocked(GameTestHelper helper) {
        Yard yard = new Yard(helper, 21);
        UUID[] id = new UUID[2];
        long[] added = new long[1];
        List<String> told = new ArrayList<>();
        Consumer<VesselLinkEvent.Restored> seen = own(id, event -> told.add(event.vessel().id() + "." + event.link().socket()));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDrone.TYPE, 0);
                    id[1] = yard.land(TestDrone.TYPE, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(id[0])
                        && TestDrone.CRAFTS.containsKey(id[1]), "no drones yet"))
                .thenExecute(() -> {
                    listen(VesselLinkEvent.Restored.class, seen);
                    TestDrone.CRAFTS.get(id[0]).links.add(BodyLink.builder("winch").otherVessel(id[1])
                            .otherBody(UUID.randomUUID()).otherSocket("hook").build());
                    added[0] = helper.getTick();
                })
                .thenWaitUntil(() -> helper.assertTrue(told.size() == 1, "told of " + told))
                .thenExecute(() -> helper.assertTrue(helper.getTick() - added[0] <= 30, "the reading came "
                        + (helper.getTick() - added[0]) + " ticks after the link, with vessels.linkWatchTicks at 10"))
                // Quelques lectures où le corps lève, puis il va mieux.
                .thenExecute(() -> TestDrone.CRAFTS.get(id[0]).failingLinks = true)
                .thenIdle(40)
                .thenExecute(() -> TestDrone.CRAFTS.get(id[0]).failingLinks = false)
                .thenIdle(40)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    helper.assertTrue(TestDrone.CRAFTS.get(id[0]).failedReads > 0, "the service never read the failing body");
                    helper.assertTrue(told.size() == 1, "an attach that never left was told restored: " + told);
                    yard.close();
                })
                .thenSucceed();
    }

    /** Poser ailleurs un véhicule amarré emmène l'autre, à sa place par rapport à lui ; un mod peut le laisser. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 800)
    public static void aDockedPairLandsTogetherUnlessAModLeavesOneBehind(GameTestHelper helper) {
        Yard yard = new Yard(helper, 15);
        UUID[] id = new UUID[2];
        int[] placed = new int[1];
        int[] asked = new int[1];
        boolean[] leave = new boolean[1];
        Consumer<fr.eriniumgroup.space.api.event.VesselPlaceEvent> seen = own(id, event -> placed[0]++);
        Consumer<fr.eriniumgroup.space.api.event.VesselTowEvent> tow = own(id, event -> {
            asked[0]++;
            event.setFollows(!leave[0]);
        });
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDrone.KEPT, 0);
                    id[1] = yard.land(TestDrone.KEPT, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(id[0])
                        && TestDrone.CRAFTS.containsKey(id[1]), "no drones yet"))
                .thenExecute(() -> {
                    TestDrone first = TestDrone.CRAFTS.get(id[0]);
                    TestDrone second = TestDrone.CRAFTS.get(id[1]);
                    helper.assertTrue(DockResult.DOCKED.equals(yard.vessels.dock(id[0], "winch", id[1], "hook")),
                            "docked");
                    listen(fr.eriniumgroup.space.api.event.VesselPlaceEvent.class, seen);
                    listen(fr.eriniumgroup.space.api.event.VesselTowEvent.class, tow);
                    double apart = second.location.position().x() - first.location.position().x();
                    yard.vessels.land(id[0], HOME, Surface.MAIN, yard.site.at(12));
                    helper.assertTrue(Math.abs(first.location.position().x() - yard.site.at(12).position().x()) < 0.01,
                            "the leader is at " + first.location);
                    helper.assertTrue(Math.abs(second.location.position().x() - first.location.position().x() - apart)
                            < 0.01, "the other was left at " + second.location);
                    helper.assertTrue(first.links.size() == 1 && asked[0] == 1 && placed[0] == 2,
                            "links " + first.links + ", asked " + asked[0] + ", placed " + placed[0]);
                    fr.eriniumgroup.space.core.vessels.VesselState state = yard.vessels.get(id[1]).orElseThrow()
                            .state();
                    helper.assertTrue(state instanceof fr.eriniumgroup.space.core.vessels.VesselState.Landed landed
                            && landed.at().equals(second.location), "its state is " + state);
                    // Un mod le laisse : l'amarrage est défait, il reste.
                    leave[0] = true;
                    WorldPos stays = second.location;
                    yard.vessels.land(id[0], HOME, Surface.MAIN, yard.site.at(2));
                    helper.assertTrue(second.location.equals(stays) && first.links.isEmpty(),
                            "left behind: at " + second.location + ", links " + first.links);
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    MinecraftForge.EVENT_BUS.unregister(tow);
                    yard.vessels.remove(id[1]);
                    yard.close();
                })
                .thenSucceed();
    }

    /**
     * Les partenaires d'un engin que l'on tourne le suivent comme un seul bloc, et ceux qui sont debout sur eux tournent
     * avec : le déplacement de ceux qui sont portés ne se réduit pas à une translation.
     */
    @GameTest(template = "empty", batch = "dockingTurn", timeoutTicks = 1200)
    public static void whoStandsOnADockedPartnerTurnsWithTheUnit(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 7);
        UUID buggy = sky.craft(TestDeclarations.CRAFT);
        UUID winch = sky.craft(TestDeclarations.WINCH);
        ArmorStand[] standing = new ArmorStand[1];
        Vec3d[] expected = new Vec3d[1];
        helper.startSequence()
                .thenExecute(() -> {
                    sky.fly(buggy, sky.offset(0));
                    sky.fly(winch, sky.offset(6));
                })
                .thenWaitUntil(() -> {
                    sky.force(winch);
                    sky.ready(buggy);
                    helper.assertTrue(sky.vessels.bodyOf(winch).isPresent(), "no body for the winch yet");
                })
                .thenExecute(() -> sky.pilot(buggy, GameType.CREATIVE))
                .thenIdle(10)
                .thenExecute(() -> {
                    DockResult result = sky.vessels.dock(buggy, HITCH, winch, CABLE);
                    helper.assertTrue(DockResult.DOCKED.equals(result), "docked in flight: " + result);
                    Vec3d at = held(helper, sky, winch, "winch").location().position();
                    ArmorStand stand = EntityType.ARMOR_STAND.create(sky.level);
                    stand.setPos(at.x(), at.y() + 2, at.z());
                    sky.level.addFreshEntity(stand);
                    standing[0] = stand;
                })
                .thenWaitUntil(() -> helper.assertTrue(held(helper, sky, winch, "winch").carried().contains(standing[0]),
                        "nothing stands on the winch"))
                .thenExecute(() -> {
                    WorldPos now = held(helper, sky, buggy, "buggy").location();
                    Vec3d apart = held(helper, sky, winch, "winch").location().position().minus(now.position());
                    Quat turned = Quat.axisAngle(new Vec3d(0, 1, 0), Math.PI);
                    expected[0] = now.position().plus(turned.multiply(now.orientation().conjugate()).rotate(apart));
                    held(helper, sky, buggy, "buggy").moveTo(new WorldPos(now.dimension(), now.position(), turned), false);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    Vec3d winchNow = held(helper, sky, winch, "winch").location().position();
                    helper.assertTrue(winchNow.minus(expected[0]).length() < 3, "AxionEngine did not turn the pair as one: "
                            + "the winch is at " + winchNow + " for " + expected[0]);
                    helper.assertTrue(standing[0].position().distanceTo(FlightGameTests.Sky.vec(winchNow)) < 4,
                            "the one standing on the winch was left at " + standing[0].position() + " for " + winchNow);
                    standing[0].discard();
                    sky.vessels.undock(buggy, HITCH);
                    sky.close();
                })
                .thenSucceed();
    }

    /** Un moteur qui lève en jugeant une attache la refuse : une autorisation qui échoue ne vaut pas accord. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 900)
    public static void aJudgementThatFailsRefusesTheAttachAndTheGesture(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 16);
        ServerPlayer[] player = new ServerPlayer[1];
        UUID[] id = new UUID[2];
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    player[0] = TestPlayers.connected(helper);
                    yard.players(player);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    LinkRules real = LinkProbe.rules();
                    helper.assertTrue(real != null, "no rules installed");
                    LinkProbe.install(new LinkRules() {
                        @Override
                        public String mayInteract(UUID vessel, ServerPlayer who, String action) {
                            throw new IllegalStateException("cannot tell");
                        }

                        @Override
                        public boolean mayAttach(Optional<UUID> vessel, Optional<UUID> other, String socket,
                                String otherSocket, ServerPlayer by) {
                            throw new IllegalStateException("cannot tell");
                        }
                    });
                    boolean attach;
                    String click;
                    try {
                        attach = LinkProbe.allowAttach(yard.assembly(id[0]), HITCH, Optional.of(yard.assembly(id[1])), CABLE);
                        click = LinkProbe.allowInteraction(yard.assembly(id[0]), "crochet", player[0], "attach");
                    } finally {
                        LinkProbe.install(real);
                    }
                    helper.assertTrue(!attach, "an attach that could not be judged was allowed");
                    helper.assertTrue(click != null, "a gesture that could not be judged was allowed");
                    yard.close();
                })
                .thenSucceed();
    }

    /**
     * Le joueur d'un clic n'est donné qu'à l'attache que ce clic provoque : ni à celle d'un autre engin, ni à une autre
     * quand le clic n'a rien trouvé et que l'interaction est finie.
     */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 900)
    public static void aClickThatFindsNobodyDoesNotLendItsPlayerToAnotherModsAttach(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 17);
        ServerPlayer[] player = new ServerPlayer[1];
        UUID[] id = new UUID[2];
        List<Boolean> by = new ArrayList<>();
        Consumer<VesselDockEvent> seen = own(id, event -> by.add(event.by().isPresent()));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    player[0] = TestPlayers.connected(helper);
                    yard.players(player);
                    yard.vessels.transfer(id[0], Owner.player(player[0].getUUID()));
                    yard.vessels.transfer(id[1], Owner.player(player[0].getUUID()));
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    listen(VesselDockEvent.class, seen);
                    Assembly craft = yard.assembly(id[0]);
                    Assembly winch = yard.assembly(id[1]);
                    // Le geste suivi de l'attache qu'il provoque : l'événement nomme le joueur.
                    helper.assertTrue(LinkProbe.allowInteraction(craft, "crochet", player[0], "attach") == null, "click refused");
                    helper.assertTrue(LinkProbe.allowAttach(craft, HITCH, Optional.of(winch), CABLE), "attach refused");
                    helper.assertTrue(by.equals(List.of(true)), "the player of the gesture was not named: " + by);
                    by.clear();
                    // Un clic qui n'a rien trouvé, puis l'attache d'un autre mod sur un autre engin dans le même tick.
                    helper.assertTrue(LinkProbe.allowInteraction(craft, "crochet", player[0], "attach") == null, "click refused");
                    helper.assertTrue(LinkProbe.allowAttach(winch, CABLE, Optional.of(craft), HITCH), "attach refused");
                    helper.assertTrue(by.equals(List.of(false)), "another mod's attach was given the player: " + by);
                    by.clear();
                    // Le clic est fini : plus rien ne lui est dû.
                    helper.assertTrue(LinkProbe.allowInteraction(craft, "crochet", player[0], "attach") == null, "click refused");
                    LinkProbe.interacted(craft, "crochet", player[0], "attach");
                    helper.assertTrue(LinkProbe.allowAttach(craft, HITCH, Optional.of(winch), CABLE), "attach refused");
                    helper.assertTrue(by.equals(List.of(false)), "a finished click was still lent: " + by);
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    yard.close();
                })
                .thenSucceed();
    }

    /** Les mods ne sont interrogés que pour un amarrage qui peut avoir lieu : pas pour un refus d'AxionEngine. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 900)
    public static void theModsAreAskedOnlyAboutADockThatCanHappen(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 18);
        UUID[] id = new UUID[3];
        List<String> asked = new ArrayList<>();
        Consumer<VesselDockEvent> seen = own(id, event -> asked.add(event.socket() + ">" + event.otherSocket()));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                    id[2] = yard.land(TestDeclarations.WINCH, 8);
                    listen(VesselDockEvent.class, seen);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1], id[2]))
                .thenExecute(() -> {
                    VesselService vessels = yard.vessels;
                    helper.assertTrue(DockResult.UNKNOWN_SOCKET.equals(vessels.dock(id[0], "nothing", id[1], CABLE)), "first");
                    helper.assertTrue(DockResult.UNKNOWN_SOCKET.equals(vessels.dock(id[0], HITCH, id[1], "nothing")), "second");
                    helper.assertTrue(asked.isEmpty(), "the mods were asked about a dock AxionEngine cannot make: " + asked);
                    helper.assertTrue(DockResult.DOCKED.equals(vessels.dock(id[0], HITCH, id[1], CABLE)), "docked");
                    helper.assertTrue(asked.equals(List.of(HITCH + ">" + CABLE)), "asked " + asked);
                    // La prise du buggy est prise : AxionEngine refuse, personne n'est interrogé de plus.
                    helper.assertTrue(DockResult.SOCKET_BUSY.equals(vessels.dock(id[0], HITCH, id[2], CABLE)), "busy");
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    helper.assertTrue(asked.size() == 1, "the mods were asked about a busy socket: " + asked);
                    yard.close();
                })
                .thenSucceed();
    }

    /** Une épave n'a plus de corps à amarrer, d'un côté comme de l'autre. */
    @GameTest(template = "empty", batch = "docking", timeoutTicks = 800)
    public static void aWreckHasNoBodyToDock(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 19);
        UUID[] id = new UUID[2];
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    yard.vessels.wreck(id[0]);
                    helper.assertTrue(yard.vessels.get(id[0]).orElseThrow().wrecked(), "not a wreck");
                    DockResult first = yard.vessels.dock(id[0], HITCH, id[1], CABLE);
                    DockResult second = yard.vessels.dock(id[1], CABLE, id[0], HITCH);
                    helper.assertTrue(DockResult.NO_BODY.equals(first) && DockResult.NO_BODY.equals(second),
                            "a wreck docked: " + first + ", " + second);
                    helper.assertTrue(yard.vessels.links(id[1]).isEmpty(), "the other holds a link");
                    yard.close();
                })
                .thenSucceed();
    }

    /**
     * {@code vessels.dockReach} se mesure entre les origines des corps (pas entre leurs prises) et refuse sans interroger
     * personne ; {@code 0} n'en met aucune.
     */
    @GameTest(template = "empty", batch = "dockingReach", timeoutTicks = 800)
    public static void theDockReachIsMeasuredBetweenBodyOriginsAndRefusesFarVessels(GameTestHelper helper) {
        Yard yard = new Yard(helper, 20);
        UUID[] id = new UUID[2];
        List<String> asked = new ArrayList<>();
        Consumer<VesselDockEvent> seen = own(id, event -> asked.add("asked"));
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDrone.TYPE, 0);
                    id[1] = yard.land(TestDrone.TYPE, 8);
                    listen(VesselDockEvent.class, seen);
                })
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(id[0])
                        && TestDrone.CRAFTS.containsKey(id[1]), "no drones yet"))
                .thenExecute(() -> {
                    // Huit blocs entre leurs origines.
                    Settings.hold(SpaceConfig.DOCK_REACH, 7.5);
                    DockResult far = yard.vessels.dock(id[0], "hook", id[1], "winch");
                    helper.assertTrue(DockResult.UNREACHABLE.equals(far), "8 blocks apart with a reach of 7.5: " + far);
                    helper.assertTrue(asked.isEmpty(), "the mods were asked about a dock that is too far: " + asked);
                    helper.assertTrue(TestDrone.CRAFTS.get(id[0]).docked.isEmpty(), "the body was asked");
                    Settings.hold(SpaceConfig.DOCK_REACH, 8.5);
                    DockResult near = yard.vessels.dock(id[0], "hook", id[1], "winch");
                    helper.assertTrue(DockResult.DOCKED.equals(near), "8 blocks apart with a reach of 8.5: " + near);
                    helper.assertTrue(yard.vessels.undock(id[0], "hook"), "not undocked");
                    Settings.hold(SpaceConfig.DOCK_REACH, 0);
                    helper.assertTrue(DockResult.DOCKED.equals(yard.vessels.dock(id[0], "hook", id[1], "winch")),
                            "no limit at 0");
                    MinecraftForge.EVENT_BUS.unregister(seen);
                    Settings.release(SpaceConfig.DOCK_REACH);
                    yard.close();
                })
                .thenSucceed();
    }


    // Les commandes d'administration

    @GameTest(template = "empty", batch = "docking", timeoutTicks = 900)
    public static void theAdministrationCommandsDockUndockAndRead(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Yard yard = new Yard(helper, 10);
        UUID[] id = new UUID[2];
        helper.startSequence()
                .thenWaitUntil(yard::loaded)
                .thenExecute(() -> {
                    id[0] = yard.land(TestDeclarations.CRAFT, 0);
                    id[1] = yard.land(TestDeclarations.WINCH, 4);
                })
                .thenWaitUntil(() -> yard.simulated(id[0], id[1]))
                .thenExecute(() -> {
                    MinecraftServer server = helper.getLevel().getServer();
                    Said operator = new Said(server, 4);
                    Said nobody = new Said(server, 0);
                    // Sans droit d'opérateur, la commande n'existe pas.
                    helper.assertTrue(nobody.run("space dock " + id[0] + " " + HITCH + " " + id[1] + " " + CABLE) == 0
                            && yard.vessels.links(id[0]).isEmpty(), "a command without rights docked");
                    helper.assertTrue(operator.run("space dock " + id[0] + " " + HITCH + " " + id[1] + " " + CABLE) == 1,
                            "dock failed: " + operator.said);
                    helper.assertTrue(yard.vessels.links(id[0]).size() == 1, "the command did not dock");
                    helper.assertTrue(operator.run("space dock " + id[0] + " " + HITCH + " " + id[1] + " " + CABLE) == 0
                            && operator.said.stream().anyMatch(line -> line.toLowerCase().contains("busy")),
                            "a second dock was not refused clearly: " + operator.said);
                    operator.said.clear();
                    helper.assertTrue(operator.run("space links " + id[0]) == 1
                            && operator.said.stream().anyMatch(line -> line.contains(HITCH) && line.contains(CABLE)),
                            "links: " + operator.said);
                    operator.said.clear();
                    helper.assertTrue(operator.run("space energy " + id[0]) == 2
                            && operator.said.stream().anyMatch(line -> line.contains("20")), "energy: " + operator.said);
                    operator.said.clear();
                    helper.assertTrue(operator.run("space energy " + id[1]) == 0
                            && operator.said.stream().anyMatch(line -> line.toLowerCase().contains("no energy")),
                            "a winch has energy: " + operator.said);
                    helper.assertTrue(nobody.run("space undock " + id[0] + " " + HITCH) == 0
                            && yard.vessels.links(id[0]).size() == 1, "a command without rights undocked");
                    helper.assertTrue(operator.run("space undock " + id[0] + " " + HITCH) == 1
                            && yard.vessels.links(id[0]).isEmpty(), "undock failed: " + operator.said);
                    helper.assertTrue(operator.run("space undock " + id[0] + " " + HITCH) == 0, "freed twice");
                    helper.assertTrue(operator.run("space dock " + UUID.randomUUID() + " a " + id[1] + " b") == 0,
                            "a vessel that does not exist");
                    yard.close();
                })
                .thenSucceed();
    }

    // Ce que les essais partagent

    private static PilotableBody held(GameTestHelper helper, FlightGameTests.Sky sky, UUID id, String name) {
        Optional<PilotableBody> body = sky.vessels.bodyOf(id).filter(PilotableBody.class::isInstance)
                .map(PilotableBody.class::cast);
        helper.assertTrue(body.isPresent(), "no body for the " + name + ": " + sky.vessels.get(id).map(v -> v.state()
                + " body missing " + v.bodyMissing() + " wrecked " + v.wrecked()));
        return body.get();
    }

    private static void denied(GameTestHelper helper, Runnable request) {
        try {
            request.run();
        } catch (SpaceRefusedException e) {
            helper.assertTrue(e.reason().equals(SpaceRefusedException.NOT_ALLOWED), "refused for " + e.reason());
            return;
        }
        helper.fail("a request without the right was not refused");
    }

    /** L'écouteur n'entend que ce qui touche les véhicules de l'essai : les essais d'un lot tournent ensemble. */
    private static <E extends VesselEvent> Consumer<E> own(UUID[] id, Consumer<E> inner) {
        return event -> {
            java.util.Set<UUID> mine = new java.util.HashSet<>(java.util.Arrays.asList(id));
            boolean ours = mine.contains(event.vessel().id())
                    || event instanceof VesselDockEvent dock && mine.contains(dock.other().id());
            if (ours) {
                inner.accept(event);
            }
        };
    }

    private static String describe(List<EnergyReading.Store> stores) {
        return stores.stream().map(one -> one.name() + " " + one.amount() + "/" + one.capacity()).toList().toString();
    }

    @SuppressWarnings("unchecked")
    private static <T extends Event> void listen(Class<T> type, Consumer<T> listener) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, listener);
    }

    /** Un corps de mod qui n'est qu'une clé : celle d'un engin d'AxionEngine. */
    private static final class Stand implements VesselBody {
        private final UUID key;
        private final WorldPos at;

        Stand(UUID key, WorldPos at) {
            this.key = key;
            this.at = at;
        }

        @Override
        public WorldPos location() {
            return at;
        }

        @Override
        public Pose pose() {
            return Pose.at(SpacePos.origin(StarSystem.DEFAULT));
        }

        @Override
        public void teleport(Pose pose) {
        }

        @Override
        public void release() {
        }

        @Override
        public Optional<UUID> key() {
            return Optional.of(key);
        }
    }

    /** Une source de commande qui garde ce qu'on lui dit. */
    private static final class Said implements CommandSource {
        final List<String> said = new ArrayList<>();
        private final MinecraftServer server;
        private final int level;

        Said(MinecraftServer server, int level) {
            this.server = server;
            this.level = level;
        }

        int run(String command) {
            CommandSourceStack source = new CommandSourceStack(this, Vec3.ZERO, Vec2.ZERO, server.overworld(), level,
                    "docking", Component.literal("docking"), server, null);
            return server.getCommands().performPrefixedCommand(source, command);
        }

        @Override
        public void sendSystemMessage(Component message) {
            said.add(message.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    /** Deux ou trois véhicules posés sur un sol à eux, et ce qu'il faut pour les lire. */
    static final class Yard {
        private final GameTestHelper helper;
        final AxionBodyGameTests.Site site;
        final VesselService vessels;
        private final List<UUID> ids = new ArrayList<>();
        private final List<ServerPlayer> players = new ArrayList<>();
        private boolean floor;

        Yard(GameTestHelper helper, int number) {
            this.helper = helper;
            this.site = new AxionBodyGameTests.Site(helper, 60 + number);
            this.vessels = SpaceApi.require(helper.getLevel().getServer()).vessels();
        }

        void loaded() {
            site.loaded();
        }

        UUID land(Id type, int east) {
            if (!floor) {
                floor = true;
                site.floor();
            }
            UUID id = site.landAt(type, east);
            ids.add(id);
            return id;
        }

        void players(ServerPlayer[] connected) {
            players.addAll(List.of(connected));
        }

        PilotableBody pilotable(UUID id) {
            return vessels.bodyOf(id).filter(PilotableBody.class::isInstance).map(PilotableBody.class::cast)
                    .orElseThrow(() -> new net.minecraft.gametest.framework.GameTestAssertException("no body for " + id));
        }

        UUID key(UUID id) {
            return pilotable(id).key().orElseThrow();
        }

        Assembly assembly(UUID id) {
            return AxionApi.get().assemblies().byId(key(id))
                    .orElseThrow(() -> new net.minecraft.gametest.framework.GameTestAssertException("no craft for " + id));
        }

        /** Ces véhicules ont leur corps, prêt et simulé : AxionEngine n'attache que des engins dont la definition est lue. */
        void simulated(UUID... all) {
            for (UUID id : all) {
                PilotableBody body = vessels.bodyOf(id).filter(PilotableBody.class::isInstance)
                        .map(PilotableBody.class::cast).orElse(null);
                helper.assertTrue(body != null && body.ready(), "no craft yet for " + id);
                assembly(id);
            }
        }

        void close() {
            for (UUID id : ids) {
                if (vessels.get(id).isPresent()) {
                    vessels.remove(id);
                }
                TestDrone.CRAFTS.remove(id);
            }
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
