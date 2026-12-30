package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.AtmosphereEntryEvent;
import fr.eriniumgroup.space.api.event.AtmosphereExitEvent;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.api.event.TravelPermissionEvent;
import fr.eriniumgroup.space.api.event.VesselArriveEvent;
import fr.eriniumgroup.space.api.event.VesselDepartEvent;
import fr.eriniumgroup.space.api.event.VesselLeaveEvent;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.time.UniverseClock;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.SpaceServer;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les véhicules par la seule API des mods, horloge avancée à la main. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class VehicleGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    private static final Id MOON = Id.parse("eriniumspace:moon");

    private static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    private static <T extends Event> Consumer<T> listen(Class<T> type, Consumer<T> listener) {
        Consumer<T> registered = listener::accept;
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, registered);
        return registered;
    }

    private static Vessel ship(SpaceService space, Id type, Owner owner) {
        return space.vessels().request(type).owner(owner).at(Destination.orbit(HOME)).create();
    }

    /** Fait passer l'heure jusqu'à l'arrivée et la traite. */
    private static void arrive(GameTestHelper helper, Vessel vessel) {
        VesselState.Travelling leg = (VesselState.Travelling) space(helper).vessels().get(vessel.id()).orElseThrow()
                .state();
        UniverseClock clock = SpaceServer.get().simulation().clock();
        clock.advance(Math.max(0, leg.arrival() - clock.time()) / clock.rate() + 1);
        SpaceServer.get().finishTrips();
    }

    private static String refusal(GameTestHelper helper, Runnable action) {
        try {
            action.run();
        } catch (SpaceRefusedException e) {
            return e.reason().path();
        }
        helper.fail("nothing was refused");
        return "";
    }

    private static double distance(SpaceService space, Vessel vessel, Pose at) {
        return space.poseOf(vessel.ref()).orElseThrow().position().distanceTo(at.position());
    }

    /** Sans changement de monde, rien chez le client ne dit que le déplacement a eu lieu : le serveur l'annonce. */
    @GameTest(template = "empty", batch = "vehicles", timeoutTicks = 200)
    public static void aPassageWithinOneWorldAnnouncesTheArrival(GameTestHelper helper) {
        ServerPlayer player = TestPlayers.connected(helper);
        BlockPos from = helper.absolutePos(new BlockPos(0, 2, 0));
        player.teleportTo(from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
        space(helper).transits().request(helper.getLevel(), from.offset(4, 0, 0))
                .passengers(List.of(player)).effect(new Id(EriniumSpace.ID, "test_veil"), new CompoundTag()).start();
        List<Byte> stages = new ArrayList<>();
        helper.succeedWhen(() -> {
            EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
            channel.runPendingTasks();
            Object message;
            while ((message = channel.readOutbound()) != null) {
                if (message instanceof ClientboundCustomPayloadPacket payload) {
                    SpaceNetwork.transitStage(payload.getIdentifier(), payload.getData()).ifPresent(stages::add);
                }
            }
            helper.assertTrue(stages.equals(List.of(SpaceNetwork.TRANSIT_START, SpaceNetwork.TRANSIT_SWAP,
                    SpaceNetwork.TRANSIT_ARRIVED)), "stages " + stages);
        });
    }

    /** Un état d'un mod : le véhicule suit son ancrage, le moteur ne l'en sort pas, et il s'en sort comme d'un autre. */
    @GameTest(template = "empty", batch = "vehicles")
    public static void aModPutsAVesselInAStateOfItsOwn(GameTestHelper helper) {
        SpaceService space = space(helper);
        VesselService vessels = space.vessels();
        Vessel ship = ship(space, TestDeclarations.SHIP, Owner.player(UUID.randomUUID()));
        VesselState.Custom wreck = new VesselState.Custom(Id.parse("eriniumspace:test/wreck"),
                new Anchor(Ref.body(MOON), Motion.fixed(5000, 0, 0)), "{\"by\":\"test\"}", 1);
        Vessel entered = vessels.enter(ship.id(), wreck);
        helper.assertTrue(entered.state().equals(wreck), "not in the state: " + entered.state());
        Pose moon = space.poseOf(Ref.body(MOON)).orElseThrow();
        double away = distance(space, ship, moon);
        helper.assertTrue(Math.abs(away - 5000) < 1e-3, "not where its anchor puts it: " + away);
        UniverseClock clock = SpaceServer.get().simulation().clock();
        clock.advance(100);
        SpaceServer.get().finishTrips();
        helper.assertTrue(vessels.get(ship.id()).orElseThrow().state().equals(wreck), "the engine took it out");
        Vessel born = vessels.request(TestDeclarations.SHIP).state(wreck).create();
        helper.assertTrue(born.state().equals(wreck), "not born in the state: " + born.state());
        vessels.travel(ship.id(), Destination.orbit(HOME));
        helper.assertTrue(vessels.get(ship.id()).orElseThrow().state() instanceof VesselState.Travelling,
                "it did not leave");
        vessels.abort(ship.id());
        vessels.park(born.id(), Destination.orbit(MOON));
        helper.assertTrue(vessels.get(born.id()).orElseThrow().state() instanceof VesselState.Parked, "not parked");
        vessels.remove(ship.id());
        vessels.remove(born.id());
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "vehicles")
    public static void anOwnerFliesSeveralVesselsAndCanStop(GameTestHelper helper) {
        SpaceService space = space(helper);
        VesselService vessels = space.vessels();
        Owner owner = Owner.player(UUID.randomUUID());
        Vessel first = ship(space, TestDeclarations.SHIP, owner);
        Vessel second = ship(space, TestDeclarations.SHIP, owner);
        helper.assertTrue(vessels.ownedBy(owner).size() == 2, "two vessels expected");

        List<UUID> arrived = new ArrayList<>();
        Consumer<VesselArriveEvent> arrivals = listen(VesselArriveEvent.class, e -> arrived.add(e.vessel().id()));
        Destination moon = Destination.orbit(MOON);
        vessels.travel(first.id(), moon);
        helper.assertTrue(refusal(helper, () -> vessels.travel(first.id(), moon)).equals("busy"), "left twice");
        helper.assertTrue(refusal(helper, () -> vessels.drive(first.id(), space.poseOf(second.ref()).orElseThrow()))
                .equals("busy"), "driven while travelling");
        Pose midway = space.poseOf(first.ref()).orElseThrow();
        Vessel stopped = vessels.abort(first.id());
        helper.assertTrue(stopped.state() instanceof VesselState.Free, "abort did not free it: " + stopped.state());
        helper.assertTrue(distance(space, first, midway) < 1, "it moved when stopped");

        vessels.travel(second.id(), moon);
        arrive(helper, second);
        helper.assertTrue(vessels.get(second.id()).orElseThrow().state().equals(new VesselState.Parked(moon)),
                "not parked at the moon");
        helper.assertTrue(arrived.contains(second.id()) && !arrived.contains(first.id()), "wrong arrivals");

        // Rejoindre un autre véhicule, puis piloter soi-même.
        vessels.travel(first.id(), Destination.vessel(second.id()));
        arrive(helper, first);
        helper.assertTrue(distance(space, first, space.poseOf(second.ref()).orElseThrow()) < 1, "not alongside");
        Pose driven = Pose.at(space.poseOf(second.ref()).orElseThrow().position().plus(new Vec3d(123, 0, 0)));
        vessels.drive(second.id(), driven);
        helper.assertTrue(distance(space, second, driven) < 1e-6, "not where it was driven");

        MinecraftForge.EVENT_BUS.unregister(arrivals);
        vessels.remove(first.id());
        vessels.remove(second.id());
        helper.assertTrue(vessels.ownedBy(owner).isEmpty(), "not removed");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "vehicles")
    public static void aDepartureCanBeRefusedOrTimedByTheVehicle(GameTestHelper helper) {
        SpaceService space = space(helper);
        VesselService vessels = space.vessels();
        CompoundTag heavy = new CompoundTag();
        heavy.putInt("Mass", 300);
        Vessel cargo = vessels.request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).data(heavy).create();
        vessels.travel(cargo.id(), Destination.orbit(MOON));
        VesselState.Travelling leg = (VesselState.Travelling) vessels.get(cargo.id()).orElseThrow().state();
        helper.assertTrue(leg.planner().equals(TestDeclarations.SLOW) && Math.abs(leg.arrival() - leg.departure() - 300)
                < 1e-6, "the planner was not asked about the vehicle: " + leg);
        vessels.park(cargo.id(), Destination.orbit(HOME));

        Consumer<VesselDepartEvent> veto = listen(VesselDepartEvent.class, e -> {
            if (e.vessel().id().equals(cargo.id())) {
                e.setCanceled(true);
            }
        });
        helper.assertTrue(refusal(helper, () -> vessels.travel(cargo.id(), Destination.orbit(MOON)))
                .equals("cancelled"), "the veto was ignored");
        MinecraftForge.EVENT_BUS.unregister(veto);
        helper.assertTrue(vessels.get(cargo.id()).orElseThrow().state() instanceof VesselState.Parked,
                "a refused vessel moved");

        ServerPlayer player = TestPlayers.connected(helper);
        Destination gate = new Destination(TestDeclarations.GATE, "one");
        Vessel mine = ship(space, TestDeclarations.SHIP, Owner.player(player.getUUID()));
        helper.assertTrue(!vessels.mayTravel(player, mine.id(), gate), "the gate lets anyone through");
        helper.assertTrue(refusal(helper, () -> vessels.travel(player, mine.id(), gate)).equals("not_allowed"),
                "travelled through a closed gate");
        helper.assertTrue(refusal(helper, () -> vessels.travel(mine.id(),
                new Destination(Id.parse("nothing:here"), "x"))).equals("unreachable"), "went to an unknown place");
        vessels.travel(mine.id(), gate);
        vessels.remove(mine.id());
        vessels.remove(cargo.id());
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /** Un passage de joueur dure ce que son voile demande, mais un mod qui n'en veut pas peut demander plus court. */
    @GameTest(template = "empty", batch = "vehicles_short_passage", timeoutTicks = 200)
    public static void aModMayAskForAPassageShorterThanTheVeil(GameTestHelper helper) {
        SpaceService space = space(helper);
        ServerPlayer quick = TestPlayers.connected(helper);
        ServerPlayer slow = TestPlayers.connected(helper);
        BlockPos from = helper.absolutePos(new BlockPos(0, 2, 0));
        for (ServerPlayer player : List.of(quick, slow)) {
            player.teleportTo(from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
        }
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    space.transits().request(helper.getLevel(), from.offset(4, 0, 0)).passengers(List.of(quick))
                            .minimumTicks(2).start();
                    space.transits().request(helper.getLevel(), from.offset(4, 0, 0)).passengers(List.of(slow)).start();
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(!space.transits().pending(quick.getUUID()), "the short passage still waits");
                    helper.assertTrue(space.transits().pending(slow.getUUID()), "the default passage no longer waits");
                })
                .thenWaitUntil(() -> helper.assertTrue(!space.transits().pending(slow.getUUID()), "in transit"))
                .thenExecute(() -> {
                    helper.getLevel().getServer().getPlayerList().remove(quick);
                    helper.getLevel().getServer().getPlayerList().remove(slow);
                })
                .thenSucceed();
    }

    /** Le minimum d'un trajet est celui du serveur, sauf pour un planificateur qui dit le sien. */
    @GameTest(template = "empty", batch = "vehicles")
    public static void aPlannerMaySetItsOwnShortestVoyage(GameTestHelper helper) {
        VesselService vessels = space(helper).vessels();
        CompoundTag data = new CompoundTag();
        data.putBoolean("Hop", true);
        Vessel hop = vessels.request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).data(data).create();
        helper.assertTrue(vessels.estimate(hop.id(), Destination.orbit(MOON)).orElseThrow() == 2, "estimate "
                + vessels.estimate(hop.id(), Destination.orbit(MOON)));
        vessels.travel(hop.id(), Destination.orbit(MOON));
        VesselState.Travelling leg = (VesselState.Travelling) vessels.get(hop.id()).orElseThrow().state();
        helper.assertTrue(Math.abs(leg.arrival() - leg.departure() - 2) < 1e-6, "a voyage of " + leg);
        vessels.remove(hop.id());
        helper.succeed();
    }

    /** Une destination du moteur se refuse à un joueur : par la règle du type de véhicule, ou par n'importe quel mod. */
    @GameTest(template = "empty", batch = "vehicles")
    public static void aModMayForbidAnEngineDestinationToAPlayer(GameTestHelper helper) {
        VesselService vessels = space(helper).vessels();
        ServerPlayer player = TestPlayers.connected(helper);
        Owner owner = Owner.player(player.getUUID());
        Destination moon = Destination.orbit(MOON);
        CompoundTag data = new CompoundTag();
        data.putBoolean("Grounded", true);
        Vessel grounded = vessels.request(TestDeclarations.SHIP).owner(owner).at(Destination.orbit(HOME)).data(data)
                .create();
        helper.assertTrue(!vessels.mayTravel(player, grounded.id(), moon), "the type rule is not asked");
        helper.assertTrue(vessels.mayTravel(player, grounded.id(), Destination.orbit(HOME)), "all is refused");

        Vessel free = ship(space(helper), TestDeclarations.SHIP, owner);
        helper.assertTrue(vessels.mayTravel(player, free.id(), moon), "refused by default");
        Consumer<TravelPermissionEvent> no = listen(TravelPermissionEvent.class, e -> {
            if (e.vessel().id().equals(free.id()) && e.player() == player && e.destination().equals(moon)) {
                e.setCanceled(true);
            }
        });
        helper.assertTrue(!vessels.mayTravel(player, free.id(), moon), "the listener is not asked");
        helper.assertTrue(refusal(helper, () -> vessels.travel(player, free.id(), moon)).equals("not_allowed"),
                "travelled anyway");
        MinecraftForge.EVENT_BUS.unregister(no);
        helper.assertTrue(vessels.mayTravel(player, free.id(), moon), "still refused");
        vessels.remove(free.id());
        vessels.remove(grounded.id());
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "vehicles")
    public static void aCrewHasSeatsAndLeavesBeforeTheVesselGoes(GameTestHelper helper) {
        SpaceService space = space(helper);
        VesselService vessels = space.vessels();
        Vessel ship = ship(space, TestDeclarations.SHIP, null);
        Vessel other = ship(space, TestDeclarations.SHIP, null);
        ServerPlayer pilot = TestPlayers.connected(helper);
        ServerPlayer passenger = TestPlayers.connected(helper);
        Entity pig = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        helper.assertTrue(vessels.board(ship.id(), pilot, CrewMember.PILOT), "the pilot could not board");
        helper.assertTrue(vessels.board(ship.id(), pig, CrewMember.PASSENGER), "the pig could not board");
        helper.assertTrue(!vessels.board(ship.id(), passenger, CrewMember.PASSENGER), "boarded a full vessel");
        helper.assertTrue(!vessels.board(other.id(), pilot, CrewMember.PILOT), "aboard two vessels");
        // Une bête qui meurt n'occupe plus sa place.
        pig.kill();
        helper.assertTrue(vessels.vesselOf(pig.getUUID()).isEmpty(), "the dead pig is still aboard");
        helper.assertTrue(vessels.board(ship.id(), passenger, CrewMember.PASSENGER), "the seat was not freed");

        List<String> order = new ArrayList<>();
        Consumer<VesselLeaveEvent> leaving = listen(VesselLeaveEvent.class, e -> {
            if (e.vessel().id().equals(ship.id())) {
                order.add(e.member() + " " + e.forced() + " " + vessels.get(ship.id()).isPresent());
                e.setCanceled(true);
            }
        });
        helper.assertTrue(refusal(helper, () -> vessels.leave(ship.id(), pilot)).equals("cancelled"),
                "a refused leave happened");
        order.clear();
        vessels.remove(ship.id());
        MinecraftForge.EVENT_BUS.unregister(leaving);
        helper.assertTrue(order.equals(List.of(pilot.getUUID() + " true true", passenger.getUUID() + " true true")),
                "the crew did not leave first: " + order);
        helper.assertTrue(vessels.get(ship.id()).isEmpty() && vessels.vesselOf(pilot.getUUID()).isEmpty(),
                "still there");
        vessels.remove(other.id());
        helper.getLevel().getServer().getPlayerList().remove(pilot);
        helper.getLevel().getServer().getPlayerList().remove(passenger);
        helper.succeed();
    }

    /** Une sortie par franchissement ; rien à l'arrivée, rien pour qui est seul. */
    @GameTest(template = "empty", batch = "vehicles", timeoutTicks = 200)
    public static void climbingAboveTheExitHeightLeavesOnce(GameTestHelper helper) {
        SpaceService space = space(helper);
        VesselService vessels = space.vessels();
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        Id overworld = Id.parse("minecraft:overworld");
        WorldPos here = new WorldPos(overworld, new Vec3d(at.getX() + 0.5, at.getY(), at.getZ() + 0.5), Quat.IDENTITY);
        Vessel flying = vessels.request(TestDeclarations.SHIP).landed(HOME, Surface.MAIN, here).create();
        Vessel held = vessels.request(TestDeclarations.SHIP).landed(HOME, Surface.MAIN, here).create();
        ServerPlayer pilot = TestPlayers.connected(helper);
        ServerPlayer stays = TestPlayers.connected(helper);
        ServerPlayer alone = TestPlayers.connected(helper);
        vessels.board(flying.id(), pilot, CrewMember.PILOT);
        vessels.board(held.id(), stays, CrewMember.PILOT);

        List<UUID> exits = new ArrayList<>();
        Consumer<AtmosphereExitEvent> watch = listen(AtmosphereExitEvent.class, e -> {
            UUID who = e.vessel().map(Vessel::id).orElseGet(() -> e.entity().orElseThrow().getUUID());
            exits.add(who);
            if (who.equals(alone.getUUID())) {
                helper.assertTrue(!e.leaving(), "a lone entity leaves by default");
            }
            if (who.equals(held.id())) {
                e.setCanceled(true);
            }
        });
        for (ServerPlayer player : List.of(pilot, stays, alone)) {
            player.teleportTo(helper.getLevel(), at.getX() + 0.5, 600, at.getZ() + 0.5, 0, 0);
        }
        helper.runAfterDelay(45, () -> {
            MinecraftForge.EVENT_BUS.unregister(watch);
            for (UUID who : List.of(flying.id(), held.id(), alone.getUUID())) {
                helper.assertTrue(exits.stream().filter(who::equals).count() == 1, "not exactly one exit: " + exits);
            }
            helper.assertTrue(vessels.get(flying.id()).orElseThrow().state() instanceof VesselState.Free,
                    "the vessel did not leave");
            helper.assertTrue(vessels.get(held.id()).orElseThrow().state() instanceof VesselState.Landed,
                    "a cancelled exit happened");
            helper.assertTrue(pilot.level() == helper.getLevel() && alone.level() == helper.getLevel(),
                    "moved without a destination");
            vessels.remove(flying.id());
            vessels.remove(held.id());
            for (ServerPlayer player : List.of(pilot, stays, alone)) {
                helper.getLevel().getServer().getPlayerList().remove(player);
            }
            helper.succeed();
        });
    }

    /** Un véhicule change de type et garde le reste ; les règles du nouveau valent aussitôt. */
    @GameTest(template = "empty", batch = "vehicles_retype")
    public static void aVesselChangesItsTypeAndKeepsTheRest(GameTestHelper helper) {
        SpaceService space = space(helper);
        VesselService vessels = space.vessels();
        Vessel hull = ship(space, TestDeclarations.HULL, null);
        CompoundTag data = new CompoundTag();
        data.putBoolean("Grounded", true);
        vessels.setData(hull.id(), data);
        ServerPlayer pilot = TestPlayers.connected(helper);
        vessels.board(hull.id(), pilot, CrewMember.PILOT);
        Vessel ship = vessels.retype(hull.id(), TestDeclarations.SHIP);
        helper.assertTrue(ship.id().equals(hull.id()) && ship.type().equals(TestDeclarations.SHIP)
                && ship.state().equals(hull.state()) && ship.data().getBoolean("Grounded")
                && ship.crew().size() == 1, "retyped " + ship);
        helper.assertTrue(vessels.get(hull.id()).orElseThrow().type().equals(TestDeclarations.SHIP), "not kept");
        helper.assertTrue(!vessels.mayTravel(pilot, hull.id(), Destination.orbit(MOON)), "the old rules remain");
        try {
            vessels.retype(hull.id(), Id.parse("eriniumspace:nothing"));
            helper.fail("an unknown type was taken");
        } catch (IllegalArgumentException expected) {
            helper.assertTrue(vessels.get(hull.id()).orElseThrow().type().equals(TestDeclarations.SHIP), "changed");
        }
        vessels.remove(hull.id());
        helper.getLevel().getServer().getPlayerList().remove(pilot);
        helper.succeed();
    }

    /** L'entrée d'atmosphère d'un trajet se choisit : la surface, l'assiette, le voile et ce qu'il dure. */
    @GameTest(template = "empty", batch = "vehicles_entry_chosen", timeoutTicks = 20000)
    public static void aModChoosesTheSurfaceTheAttitudeAndTheVeilOfAnEntry(GameTestHelper helper) {
        SpaceService space = space(helper);
        VesselService vessels = space.vessels();
        Body moon = space.universe().body(MOON).orElseThrow();
        Id second = Id.parse("eriniumspace:second");
        Id nether = Id.parse("minecraft:the_nether");
        space.bodies().put(moon.toBuilder().surface(Surface.builder(second, nether).arrival(8, 8).heights(90, 200)
                .build()).build());
        ServerPlayer pilot = TestPlayers.connected(helper);
        Vessel ship = ship(space, TestDeclarations.HULL, null);
        vessels.board(ship.id(), pilot, CrewMember.PILOT);
        Id veil = Id.parse("eriniumspace:test_entry");
        Quat turned = new Quat(0, 1, 0, 0);
        List<Id> proposed = new ArrayList<>();
        Consumer<AtmosphereEntryEvent> choose = listen(AtmosphereEntryEvent.class, e -> {
            if (e.vessel().map(found -> found.id().equals(ship.id())).orElse(false)) {
                proposed.add(e.effect());
                e.setSurface(e.body().surface(second).orElseThrow());
                e.setOrientation(before -> turned);
                e.setEffect(veil);
                e.effectData().putInt("Test", 7);
                e.setMinimumTicks(80);
            }
        });
        vessels.travel(ship.id(), Destination.surface(MOON, Surface.MAIN, 40, -24));
        arrive(helper, ship);
        MinecraftForge.EVENT_BUS.unregister(choose);
        helper.assertTrue(proposed.equals(List.of(TransitService.ATMOSPHERE)), "proposed veil " + proposed);
        List<SpaceNetwork.Transit> packets = new ArrayList<>();
        helper.startSequence()
                .thenIdle(60)
                .thenExecute(() -> {
                    TestPlayers.drainTransits(pilot, packets);
                    helper.assertTrue(space.transits().pending(pilot.getUUID()), "left before the 80 ticks asked for");
                    helper.assertTrue(packets.stream().anyMatch(packet -> packet.effect() != null
                            && packet.effect().toString().equals(veil.toString()) && packet.data().getInt("Test") == 7
                            && !packet.data().getBoolean("exit")), "veil packets " + packets);
                })
                .thenWaitUntil(() -> {
                    VesselState state = vessels.get(ship.id()).orElseThrow().state();
                    helper.assertTrue(state instanceof VesselState.Landed, "still " + state);
                })
                .thenExecute(() -> {
                    VesselState.Landed landed = (VesselState.Landed) vessels.get(ship.id()).orElseThrow().state();
                    helper.assertTrue(landed.surface().equals(second) && landed.at().dimension().equals(nether)
                            && landed.at().position().equals(new Vec3d(40.5, 90, -23.5)), "landed " + landed);
                    helper.assertTrue(landed.at().orientation().equals(turned), "attitude " + landed.at().orientation());
                    helper.assertTrue(pilot.level().dimension() == Level.NETHER, "the pilot is in "
                            + pilot.level().dimension().location());
                    vessels.park(ship.id(), Destination.orbit(MOON));
                    vessels.remove(ship.id());
                    helper.getLevel().getServer().getPlayerList().remove(pilot);
                    space.bodies().reset(MOON);
                })
                .thenSucceed();
    }

    /** L'entrée place exactement à l'altitude d'arrivée, sans regarder le terrain ; l'équipage suit, animal compris. */
    @GameTest(template = "empty", batch = "vehicles_entry", timeoutTicks = 20000)
    public static void anEntryPutsTheCrewExactlyAtTheEntryHeight(GameTestHelper helper) {
        SpaceService space = space(helper);
        VesselService vessels = space.vessels();
        ServerPlayer pilot = TestPlayers.connected(helper);
        Entity pig = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        Vessel ship = ship(space, TestDeclarations.HULL, null);
        vessels.board(ship.id(), pilot, CrewMember.PILOT);
        vessels.board(ship.id(), pig, CrewMember.PASSENGER);
        Surface moon = space.universe().body(MOON).orElseThrow().surface(Surface.MAIN).orElseThrow();
        vessels.travel(ship.id(), Destination.surface(MOON, Surface.MAIN, 40, -24));
        arrive(helper, ship);
        helper.assertTrue(space.transits().pending(pilot.getUUID()), "no transit started");
        helper.succeedWhen(() -> {
            VesselState state = vessels.get(ship.id()).orElseThrow().state();
            helper.assertTrue(state instanceof VesselState.Landed, "still " + state);
            WorldPos at = ((VesselState.Landed) state).at();
            helper.assertTrue(at.dimension().equals(moon.dimension())
                    && at.position().equals(new Vec3d(40.5, moon.entryY(), -23.5)), "landed at " + at);
            helper.assertTrue(pilot.level().dimension().location().toString().equals(moon.dimension().toString())
                    && pilot.getY() == moon.entryY(), "the pilot is at " + pilot.position());
            Entity there = helper.getLevel().getServer().getLevel(pilot.level().dimension()).getEntity(pig.getUUID());
            helper.assertTrue(there instanceof Pig, "the pig did not follow");
            helper.assertTrue(TestDeclarations.EMBODIED.contains(ship.id()) && vessels.bodyOf(ship.id()).isPresent(),
                    "no body in the world");
            vessels.park(ship.id(), Destination.orbit(MOON));
            helper.assertTrue(!TestDeclarations.EMBODIED.contains(ship.id()), "the body was not released");
            vessels.remove(ship.id());
            there.discard();
            helper.getLevel().getServer().getPlayerList().remove(pilot);
        });
    }

    /** Un point hors du pavé d'une surface n'est pas un lieu : ni départ, ni stationnement, ni création. */
    @GameTest(template = "empty", batch = "vehicles_box")
    public static void nobodyIsSentOutsideASurface(GameTestHelper helper) {
        SpaceService space = space(helper);
        Id rock = new Id(EriniumSpace.ID, "test_small_rock");
        space.bodies().put(List.of(Body.builder(rock).radius(10).parent(HOME)
                .surface(Surface.builder(Surface.MAIN, new Id("minecraft", "the_nether"))
                        .box(new Box(-100, 0, -100, 100, 255, 100)).heights(120, 200).build())
                .build()));
        Destination inside = Destination.surface(rock, Surface.MAIN, 40, -40);
        Destination outside = Destination.surface(rock, Surface.MAIN, 5000, 0);
        Vessel vessel = ship(space, TestDeclarations.SHIP, null);
        try {
            helper.assertTrue(space.vessels().estimate(vessel.id(), outside).isEmpty(), "an estimate out of the box");
            helper.assertTrue(refusal(helper, () -> space.vessels().travel(vessel.id(), outside))
                    .equals("unreachable"), "left for a point out of the box");
            for (Runnable action : List.<Runnable>of(() -> space.vessels().park(vessel.id(), outside),
                    () -> space.vessels().request(TestDeclarations.SHIP).at(outside).create())) {
                boolean refused = false;
                try {
                    action.run();
                } catch (IllegalArgumentException e) {
                    refused = true;
                }
                helper.assertTrue(refused, "parked out of the box");
            }
            helper.assertTrue(space.vessels().estimate(vessel.id(), inside).isPresent(), "inside is refused too");
        } finally {
            space.vessels().remove(vessel.id());
            space.bodies().remove(rock, RemovalPolicy.REFUSE);
        }
        helper.succeed();
    }
}
