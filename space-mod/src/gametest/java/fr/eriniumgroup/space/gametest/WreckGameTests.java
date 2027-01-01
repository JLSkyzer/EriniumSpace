package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.damage.ComponentBrokenEvent;
import fr.eriniumgroup.space.api.damage.DamageReport.Status;
import fr.eriniumgroup.space.api.damage.IntegrityLayout;
import fr.eriniumgroup.space.api.event.VesselBodyAttachedEvent;
import fr.eriniumgroup.space.api.event.VesselBodyLostEvent;
import fr.eriniumgroup.space.api.event.VesselBodyMissingEvent;
import fr.eriniumgroup.space.api.event.VesselLeaveEvent;
import fr.eriniumgroup.space.api.vessels.BodyCause;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.gametest.IntegrityGameTests.Manned;
import fr.eriniumgroup.space.gametest.IntegrityGameTests.Site;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Une épave et son engin : il reste dans le monde, libre, et sa réparation le reprend. Chaque essai a son lot, comme ceux des
 * points.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class WreckGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    private static final Id OVERWORLD = Id.parse("minecraft:overworld");
    private static final Id ZONE = new Id(EriniumSpace.ID, "test_zone");
    private static final Id PASSAGE = new Id(EriniumSpace.ID, "passage");
    private static final Id UNMANNED = new Id(EriniumSpace.ID, "unmanned");
    private static final Destination MOON = Destination.orbit(Id.parse("eriniumspace:moon"));
    private static final String DRIVER = "conducteur";
    private static final String PASSENGER = "passager";

    private WreckGameTests() {
    }

    private static long made(UUID vessel) {
        return TestDeclarations.MADE.stream().filter(vessel::equals).count();
    }

    private static IntegrityLayout hull() {
        return IntegrityLayout.builder().component("hull", 100).vital().build();
    }

    private static double apart(TestDrone one, TestDrone other) {
        return one.location().position().minus(other.location().position()).length();
    }

    private static Optional<Assembly> craft(UUID key) {
        return AxionApi.get().assemblies().byId(key).filter(Assembly::isValid);
    }

    private static List<String> causes(UUID key) {
        return craft(key).orElseThrow(() -> new GameTestAssertException("the craft is gone")).freezeCauses();
    }

    /** Un coin du monde à soi, rendu avec l'essai. */
    private static AxionBodyGameTests.Site ground(Site site, int number) {
        AxionBodyGameTests.Site ground = new AxionBodyGameTests.Site(site.helper, number);
        site.left.add(ground::close);
        return ground;
    }

    private static FlightGameTests.Sky sky(Site site, int slot) {
        FlightGameTests.Sky sky = new FlightGameTests.Sky(site.helper, slot);
        site.left.add(sky::close);
        return sky;
    }

    /** Pose un véhicule d'un joueur connecté, qui se tient à côté. */
    private static ServerPlayer owned(Site site, AxionBodyGameTests.Site ground, Id type) {
        ServerPlayer player = TestPlayers.connected(site.helper);
        site.left.add(() -> player.server.getPlayerList().remove(player));
        ground.land(type);
        ground.vessels.transfer(ground.id, Owner.player(player.getUUID()));
        WorldPos near = ground.at(3);
        player.teleportTo(ground.level, near.position().x(), near.position().y(), near.position().z(), 0, 0);
        return player;
    }

    /** Ce que les mods apprennent des corps de ce véhicule. */
    private static List<BodyCause> attached(Site site, Supplier<UUID> vessel) {
        List<BodyCause> told = new ArrayList<>();
        site.listen(VesselBodyAttachedEvent.class, event -> {
            if (event.vessel().id().equals(vessel.get())) {
                told.add(event.cause());
            }
        });
        return told;
    }

    // Ce qu'on fait d'une épave avant que sa perte soit acquise

    /** Menée ailleurs avant la fin du lot qui l'a perdue, par celui qui écrit le lot ou par un écouteur du coup. */
    @GameTest(template = "empty", batch = "wreck_moved", timeoutTicks = 400)
    public static void aWreckMovedInItsBatchKeepsItsCraft(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_moved");
        FlightGameTests.Sky sky = sky(site, 22);
        VesselService vessels = site.space.vessels();
        UUID called = sky.craft(TestDrone.KEPT);
        UUID hit = sky.craft(TestDrone.KEPT);
        sky.fly(called, sky.offset(0));
        sky.fly(hit, sky.offset(50_000));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.keySet().containsAll(List.of(called, hit)), "no body yet"))
                .thenExecute(site.step(() -> {
                    site.batch(() -> {
                        vessels.wreck(called);
                        vessels.release(called, site.fixed(5, 0, 0));
                    });
                    site.dress(Ref.vessel(hit), hull());
                    site.listen(ComponentBrokenEvent.class, event -> {
                        if (event.request().target().equals(Ref.vessel(hit))) {
                            site.check(vessels.get(hit).orElseThrow().wrecked(), "not a wreck when its batch is done");
                            vessels.release(hit, site.fixed(9, 0, 0));
                        }
                    });
                    site.batch(() -> site.same(Status.DESTROYED, site.hit(Ref.vessel(hit), 100).status(), "the hit"));
                    for (UUID id : List.of(called, hit)) {
                        String what = id.equals(called) ? "the one a mod wrecked" : "the one that was hit";
                        Vessel vessel = vessels.get(id).orElseThrow();
                        TestDrone drone = TestDrone.CRAFTS.get(id);
                        site.check(drone.valid(), "the craft of a wreck was removed: " + what);
                        site.check(vessel.wrecked() && vessels.bodyOf(id).isEmpty(), "no wreck any more: " + what);
                        site.check(vessel.state() instanceof VesselState.Free, "where it is: " + vessel.state());
                        site.same(Set.of(), drone.holds, "what still holds its craft");
                    }
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Perdue, réparée, perdue de nouveau dans le même lot : l'engin est toujours là, et la perte n'est dite qu'une fois. */
    @GameTest(template = "empty", batch = "wreck_twice", timeoutTicks = 400)
    public static void aWreckRepairedAndWreckedInOneBatchKeepsItsCraft(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_twice");
        Manned craft = Manned.flying(site);
        int[] losses = new int[1];
        site.listen(VesselBodyLostEvent.class, event -> losses[0] += event.vessel().id().equals(craft.id) ? 1 : 0);
        helper.startSequence()
                .thenWaitUntil(craft::embodied)
                .thenExecute(site.step(() -> {
                    VesselService vessels = site.space.vessels();
                    TestDrone drone = craft.drone();
                    site.batch(() -> {
                        vessels.wreck(craft.id);
                        vessels.repair(craft.id);
                        vessels.wreck(craft.id);
                    });
                    site.check(drone.valid(), "the craft of a wreck was removed");
                    site.check(craft.vessel().wrecked() && vessels.bodyOf(craft.id).isEmpty(), "no wreck any more");
                    site.same(1, losses[0], "times its loss was told");
                    site.same(Set.of(), drone.holds, "what still holds its craft");
                    vessels.repair(craft.id);
                    site.same(Optional.<VesselBody>of(drone), vessels.bodyOf(craft.id), "its body once it is repaired");
                    site.same(1L, made(craft.id), "bodies made");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Dans un lot qu'on abandonne, ni la perte ni la réparation ne laissent de trace. */
    @GameTest(template = "empty", batch = "wreck_given_up", timeoutTicks = 400)
    public static void aBatchGivenUpChangesNothingOfTheCraft(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_given_up");
        Manned craft = Manned.flying(site);
        List<BodyCause> told = attached(site, () -> craft.id);
        helper.startSequence()
                .thenWaitUntil(craft::embodied)
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    VesselService vessels = site.space.vessels();
                    TestDrone drone = craft.drone();
                    craft.board();
                    told.clear();
                    site.givingUp(() -> vessels.wreck(craft.id));
                    site.check(!craft.vessel().wrecked() && craft.crewed() && craft.got.isEmpty(), "a loss that was given up");
                    site.same(Optional.<VesselBody>of(drone), vessels.bodyOf(craft.id), "its body after a loss given up");
                    vessels.wreck(craft.id);
                    site.givingUp(() -> vessels.repair(craft.id));
                    site.check(craft.vessel().wrecked() && vessels.bodyOf(craft.id).isEmpty(), "a repair that was given up");
                    site.check(drone.valid() && drone.holds.isEmpty(), "its craft after a repair given up: " + drone.holds);
                    vessels.repair(craft.id);
                    site.same(Optional.<VesselBody>of(drone), vessels.bodyOf(craft.id), "its body once it is repaired");
                }))
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    site.same(List.of(BodyCause.LOADED), told, "the bodies that were told");
                    site.same(1L, made(craft.id), "bodies made");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    // Les autres véhicules

    /** Amarré à une épave en route vers un sol, un véhicule arrive, et la laisse où elle est. */
    @GameTest(template = "empty", batch = "wreck_docked", timeoutTicks = 1200)
    public static void aVesselDockedToAWreckArrivesWithoutIt(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_docked");
        AxionBodyGameTests.Site ground = ground(site, 94);
        FlightGameTests.Sky sky = sky(site, 22);
        VesselService vessels = site.space.vessels();
        UUID first = sky.craft(TestDrone.KEPT);
        UUID second = sky.craft(TestDrone.KEPT);
        sky.fly(first, sky.offset(0));
        sky.fly(second, sky.offset(100));
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.keySet().containsAll(List.of(first, second)), "no body yet"))
                .thenExecute(site.step(() -> {
                    site.stopTime();
                    sky.drone(first).dock("hitch", sky.drone(second), "cable");
                    sky.drone(second).dock("cable", sky.drone(first), "hitch");
                    Vec3d at = ground.at(0).position();
                    vessels.travel(first, Destination.surface(HOME, Surface.MAIN, (int) at.x(), (int) at.z()));
                    site.check(vessels.get(second).orElseThrow().state() instanceof VesselState.Travelling, "left behind");
                    vessels.wreck(second);
                    site.space.setTime(((VesselState.Travelling) vessels.get(first).orElseThrow().state()).arrival() + 1);
                }))
                .thenWaitUntil(() -> helper.assertTrue(sky.drone(first).location().dimension().equals(OVERWORLD),
                        "docked to a wreck, it never arrives: " + vessels.get(first).orElseThrow().state()))
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    site.check(vessels.get(first).orElseThrow().state() instanceof VesselState.Landed, "not landed: "
                            + vessels.get(first).orElseThrow().state());
                    site.check(sky.drone(first).docked.contains("undock hitch"), "still docked: " + sky.drone(first).docked);
                    TestDrone left = sky.drone(second);
                    site.check(left.valid() && left.location().dimension().equals(ZONE) && left.holds.isEmpty(),
                            "the craft of the wreck: " + left.location() + ", held by " + left.holds);
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** L'engin d'une épave tient sa case de la zone de vol, avant la réparation comme après. */
    @GameTest(template = "empty", batch = "wreck_cell", timeoutTicks = 400)
    public static void noVesselIsPutWhereTheCraftOfAWreckIs(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_cell");
        FlightGameTests.Sky sky = sky(site, 22);
        VesselService vessels = site.space.vessels();
        UUID first = sky.craft(TestDrone.KEPT);
        sky.fly(first, sky.offset(0));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(first), "no body yet"))
                .thenExecute(site.step(() -> {
                    site.stopTime();
                    vessels.travel(first, MOON);
                }))
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    TestDrone drone = sky.drone(first);
                    vessels.wreck(first);
                    for (String when : List.of("before the repair", "after the repair")) {
                        UUID next = sky.craft(TestDrone.KEPT);
                        sky.fly(next, sky.offset(100_000));
                        WorldPos at = sky.state(next).at();
                        double away = at.position().minus(drone.location().position()).length();
                        site.check(away > 1000, when + ", a vessel was put " + away + " blocks from the craft of a wreck");
                        if (when.startsWith("before")) {
                            vessels.repair(first);
                        }
                    }
                    site.check(drone.valid(), "its craft is gone");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /**
     * En route, un véhicule tient sa case. Réparé avant la fin du lot qui l'a perdu, il la laisse : au trajet suivant, il en a
     * une autre.
     */
    @GameTest(template = "empty", batch = "wreck_place", timeoutTicks = 1200)
    public static void aPlaceOnTheWayIsGivenUpWithTheTrip(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_place");
        AxionBodyGameTests.Site ground = ground(site, 95);
        FlightGameTests.Sky sky = sky(site, 22);
        VesselService vessels = site.space.vessels();
        UUID[] next = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    site.stopTime();
                    // Les premières cases de la zone : un véhicule en route n'a de corps que si la sienne est chargée.
                    List<UUID> first = new ArrayList<>();
                    for (int i = 0; i < 4; i++) {
                        first.add(sky.craft(TestDrone.KEPT));
                        sky.fly(first.get(i), sky.offset(100_000 * i));
                        sky.force(first.get(i));
                    }
                    first.forEach(vessels::remove);
                    ground.land(TestDrone.CREWED);
                    vessels.travel(ground.id, MOON);
                }))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.get(ground.id).location().dimension().equals(ZONE),
                        "its body is not on its way yet"))
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    UUID other = sky.craft(TestDrone.KEPT);
                    sky.fly(other, sky.offset(200_000));
                    double away = sky.state(other).at().position()
                            .minus(TestDrone.CRAFTS.get(ground.id).location().position()).length();
                    site.check(away > 1000, "a vessel was put " + away + " blocks from one that is on its way");
                    vessels.remove(other);
                    site.batch(() -> {
                        vessels.wreck(ground.id);
                        vessels.repair(ground.id);
                    });
                    next[0] = sky.craft(TestDrone.KEPT);
                    sky.fly(next[0], sky.offset(0));
                    vessels.travel(ground.id, MOON);
                }))
                .thenWaitUntil(() -> helper.assertTrue(vessels.bodyOf(next[0]).isPresent() && vessels.bodyOf(ground.id).isPresent(),
                        "no body yet"))
                .thenExecute(site.step(() -> {
                    double away = apart(TestDrone.CRAFTS.get(next[0]), TestDrone.CRAFTS.get(ground.id));
                    site.check(away > 1000, "two vessels share a place: " + away + " blocks between them");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /**
     * Perdu en vol et réparé, un véhicule est là où son engin a dérivé, et le moteur le retient de nouveau si personne n'est
     * près de lui.
     */
    @GameTest(template = "empty", batch = "wreck_drift", timeoutTicks = 400)
    public static void aVesselRepairedInFlightGoesOnFromWhereItDrifted(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_drift");
        FlightGameTests.Sky sky = sky(site, 22);
        VesselService vessels = site.space.vessels();
        UUID id = sky.craft(TestDrone.KEPT);
        sky.fly(id, sky.offset(0));
        VesselState.Flying[] before = new VesselState.Flying[1];
        boolean[] atOnce = new boolean[1];
        site.listen(VesselBodyLostEvent.class, event -> {
            if (event.vessel().id().equals(id) && atOnce[0]) {
                vessels.repair(id);
            }
        });
        helper.startSequence()
                .thenExecute(site.step(() -> sky.force(id)))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(id)
                        && sky.drone(id).holds.contains(UNMANNED), "nobody is there, and it is not held yet"))
                .thenExecute(site.step(() -> {
                    before[0] = sky.state(id);
                    vessels.wreck(id);
                    TestDrone drone = sky.drone(id);
                    drone.location = new WorldPos(ZONE, drone.location().position().plus(new Vec3d(6, 0, 8)),
                            drone.location().orientation());
                }))
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    TestDrone drone = sky.drone(id);
                    site.same(Set.of(), drone.holds, "what holds the craft of a wreck");
                    site.same(before[0].offset(), sky.state(id).offset(), "where the wreck is");
                    vessels.repair(id);
                    site.near(before[0].offset().plus(new Vec3d(6, 0, 8).scale(drone.distanceFactor())), sky.state(id).offset(),
                            "where it is once repaired");
                    site.same(drone.location(), sky.state(id).at(), "its place in the zone");
                }))
                .thenWaitUntil(() -> helper.assertTrue(sky.drone(id).holds.equals(Set.of(UNMANNED)),
                        "nobody is there, and it is not held again: " + sky.drone(id).holds))
                .thenExecute(site.step(() -> {
                    atOnce[0] = true;
                    vessels.wreck(id);
                    site.check(!vessels.get(id).orElseThrow().wrecked(), "not repaired");
                }))
                .thenIdle(5)
                .thenExecute(site.step(() -> site.same(Set.of(UNMANNED), sky.drone(id).holds,
                        "what holds a craft repaired at once, with nobody there")))
                .thenExecute(site::close).thenSucceed();
    }

    /** Un autre véhicule a pris l'engin d'une épave : il le garde, et l'épave en reçoit un neuf. */
    @GameTest(template = "empty", batch = "wreck_taken", timeoutTicks = 400)
    public static void aCraftAnotherVesselTookIsNotTakenBack(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_taken");
        AxionBodyGameTests.Site ground = ground(site, 96);
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    VesselService vessels = ground.vessels;
                    ground.floor();
                    UUID wreck = vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME)).create().id();
                    UUID taker = vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME)).create().id();
                    site.left.add(() -> List.of(wreck, taker).forEach(vessels::remove));
                    TestDrone old = TestDrone.keyed(ground.at(0));
                    TestDrone.GIVEN.put(wreck, old);
                    vessels.land(wreck, HOME, Surface.MAIN, ground.at(0));
                    site.same(old.key(), vessels.get(wreck).orElseThrow().bodyKey(), "its craft");
                    vessels.wreck(wreck);
                    TestDrone.GIVEN.put(taker, old);
                    vessels.land(taker, HOME, Surface.MAIN, ground.at(0));
                    site.same(Optional.<VesselBody>of(old), vessels.bodyOf(taker), "the craft of the one that took it");
                    site.same(Optional.empty(), vessels.get(wreck).orElseThrow().bodyKey(), "what the wreck says of its craft");
                    vessels.repair(wreck);
                    site.check(vessels.bodyOf(wreck).filter(body -> body != old).isPresent(), "its new body: "
                            + vessels.bodyOf(wreck));
                    site.same(Optional.<VesselBody>of(old), vessels.bodyOf(taker), "the craft of the other after the repair");
                }))
                .thenExecute(site::close).thenSucceed();
    }


    /** Le corps d'un mod, fait de l'engin d'AxionEngine qu'une épave avait laissé, le garde quand il est rechargé. */
    @GameTest(template = "empty", batch = "wreck_taken_away", timeoutTicks = 2000)
    public static void theCraftTakenByTheBodyOfAModStaysItsOwn(GameTestHelper helper) {
        UUID[] taker = new UUID[1];
        unloaded(helper, 106, (site, ground, key) -> {
            ground.vessels.wreck(ground.id);
            taker[0] = ground.vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME)).create().id();
            site.left.add(() -> ground.vessels.remove(taker[0]));
            TestDrone body = TestDrone.keyed(ground.at(0));
            body.key = key;
            TestDrone.GIVEN.put(taker[0], body);
            ground.vessels.land(taker[0], HOME, Surface.MAIN, ground.at(0));
            site.same(Optional.<VesselBody>of(body), ground.vessels.bodyOf(taker[0]), "the body of the one that took it");
            site.same(Optional.empty(), ground.vessel().bodyKey(), "what the wreck says of its craft");
        }, ground -> {
        }, (site, ground, key) -> {
            site.same(List.of(), causes(key), "what holds a craft taken by another");
            site.same(Optional.empty(), ground.vessel().bodyKey(), "what the wreck says of its craft once it is back");
            ground.vessels.repair(ground.id);
            site.check(ground.vessels.bodyOf(ground.id).flatMap(VesselBody::key).filter(own -> !own.equals(key)).isPresent(),
                    "its new body: " + ground.vessels.bodyOf(ground.id));
            site.check(craft(key).isPresent(), "the craft of the other is gone");
            craft(key).orElseThrow().remove();
        });
    }

    // La réparation reprend l'engin

    /** L'équipage d'une épave réparée dès qu'on l'apprend est toujours à ses sièges, dans le même engin. */
    @GameTest(template = "empty", batch = "wreck_seated", timeoutTicks = 800)
    public static void aCrewSeatedInAWreckRepairedAtOnceStaysSeated(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site site = new Site(helper, "wreck_seated");
        AxionBodyGameTests.Site ground = ground(site, 97);
        ServerPlayer[] player = new ServerPlayer[1];
        List<BodyCause> told = attached(site, () -> ground.id);
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> player[0] = owned(site, ground, TestDeclarations.TWO_SEATS)))
                .thenWaitUntil(ground::embodied)
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    site.check(ground.body().sit(DRIVER, player[0]), "not seated");
                    key[0] = ground.body().key().orElseThrow();
                    site.listen(VesselBodyLostEvent.class, event -> {
                        if (event.vessel().id().equals(ground.id)) {
                            ground.vessels.repair(ground.id);
                        }
                    });
                    site.listen(VesselLeaveEvent.class, event -> site.check(!event.vessel().id().equals(ground.id),
                            "its crew was put down"));
                    told.clear();
                    ground.vessels.wreck(ground.id);
                }))
                .thenIdle(20)
                .thenWaitUntil(ground::embodied)
                .thenExecute(site.step(() -> {
                    site.check(!ground.vessel().wrecked(), "still a wreck");
                    site.same(key[0], ground.body().key().orElseThrow(), "its craft");
                    site.same(1, ground.crafts().size(), "crafts of the vessel");
                    site.same(Optional.of(player[0].getUUID()), ground.body().occupant(DRIVER), "who drives");
                    site.same(List.of(new CrewMember(player[0].getUUID(), CrewMember.PILOT)), ground.vessel().crew(), "its crew");
                    site.same(List.of(BodyCause.LOADED), told, "the bodies that were told");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Qui s'est assis dans l'engin libre d'une épave n'est de son équipage qu'une fois jugé, à la réparation. */
    @GameTest(template = "empty", batch = "wreck_squatter", timeoutTicks = 800)
    public static void whoSatInTheCraftOfAWreckIsJudgedOnceItIsRepaired(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site site = new Site(helper, "wreck_squatter");
        AxionBodyGameTests.Site ground = ground(site, 98);
        ServerPlayer[] player = new ServerPlayer[1];
        PilotableBody[] body = new PilotableBody[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> player[0] = owned(site, ground, TestDeclarations.TWO_SEATS)))
                .thenWaitUntil(ground::embodied)
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    body[0] = ground.body();
                    ground.vessels.wreck(ground.id);
                    CompoundTag data = new CompoundTag();
                    data.putBoolean("NoCommand", true);
                    ground.vessels.setData(ground.id, data);
                    site.check(body[0].sit(DRIVER, player[0]), "a free craft refuses a driver");
                }))
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    site.same(List.of(), ground.vessel().crew(), "the crew of a wreck");
                    ground.vessels.repair(ground.id);
                }))
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    site.same(Optional.empty(), body[0].occupant(DRIVER), "who drives without the right to");
                    site.same(List.of(), ground.vessel().crew(), "the crew once it is repaired");
                    ground.vessels.wreck(ground.id);
                    site.check(body[0].sit(PASSENGER, player[0]), "a free craft refuses a passenger");
                    ground.vessels.repair(ground.id);
                }))
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    site.same(Optional.of(player[0].getUUID()), body[0].occupant(PASSENGER), "who rides with the right to");
                    site.same(List.of(new CrewMember(player[0].getUUID(), CrewMember.PASSENGER)), ground.vessel().crew(),
                            "the crew with someone who may ride");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Un engin déchargé lors de la perte revient libre, et la réparation reprend le même. */
    @GameTest(template = "empty", batch = "wreck_unloaded", timeoutTicks = 2000)
    public static void theCraftOfAWreckComesBackFree(GameTestHelper helper) {
        unloaded(helper, 99, ground -> ground.vessels.wreck(ground.id), (site, ground, key) -> {
            site.check(ground.vessel().wrecked() && ground.vessels.bodyOf(ground.id).isEmpty(), "no wreck any more");
            site.same(List.of(), causes(key), "what holds the craft of a wreck that came back");
            site.same(Optional.of(key), ground.vessel().bodyKey(), "the craft it knows");
            ground.vessels.repair(ground.id);
            site.same(Optional.of(key), ground.vessels.bodyOf(ground.id).flatMap(VesselBody::key), "its body once repaired");
        });
    }

    /** Réparé avant que son engin soit de nouveau chargé, un véhicule l'attend et n'en reçoit pas un second. */
    @GameTest(template = "empty", batch = "wreck_repaired_away", timeoutTicks = 2000)
    public static void aWreckRepairedWhileItsCraftIsAwayFindsItAgain(GameTestHelper helper) {
        unloaded(helper, 100, ground -> {
            ground.vessels.wreck(ground.id);
            ground.vessels.repair(ground.id);
        }, (site, ground, key) -> {
            site.same(Optional.of(key), ground.vessels.bodyOf(ground.id).flatMap(VesselBody::key), "its body");
            site.same(1, ground.crafts().size(), "crafts of the vessel");
            site.same(List.of(), causes(key), "what holds a landed craft");
        });
    }

    /** La fiche d'une épave s'en va seule : son engin, chargé ou non, reste, et libre. */
    @GameTest(template = "empty", batch = "wreck_removed_away", timeoutTicks = 2000)
    public static void theCraftOfARemovedWreckStays(GameTestHelper helper) {
        unloaded(helper, 101, ground -> {
            ground.vessels.wreck(ground.id);
            ground.vessels.remove(ground.id);
        }, (site, ground, key) -> {
            site.check(craft(key).isPresent(), "the craft of a removed wreck was removed");
            site.same(List.of(), causes(key), "what holds the craft of a removed wreck");
            craft(key).orElseThrow().remove();
        });
    }

    private interface Step {
        void run(Site site, AxionBodyGameTests.Site ground, UUID key);
    }

    private static void unloaded(GameTestHelper helper, int number, Consumer<AxionBodyGameTests.Site> away, Step back) {
        unloaded(helper, number, (site, ground, key) -> {
        }, away, back);
    }

    /**
     * Décharge un engin que le moteur tenait, puis le laisse revenir.
     *
     * @param before ce qu'on fait avant qu'il ne parte
     * @param away   ce qu'on fait pendant qu'il n'est pas là
     * @param back   ce qu'on vérifie à son retour
     */
    private static void unloaded(GameTestHelper helper, int number, Step before, Consumer<AxionBodyGameTests.Site> away,
            Step back) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site site = new Site(helper, "wreck_unloaded_" + number);
        AxionBodyGameTests.Site ground = ground(site, number);
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> ground.land(TestDeclarations.CRAFT)))
                .thenWaitUntil(ground::embodied)
                .thenIdle(20)
                .thenExecute(site.step(() -> {
                    key[0] = ground.body().key().orElseThrow();
                    ground.body().hold(PASSAGE);
                    ground.body().hold(UNMANNED);
                    before.run(site, ground, key[0]);
                    ground.unforce();
                }))
                .thenWaitUntil(() -> ground.gone(key[0]))
                .thenExecute(site.step(() -> {
                    away.accept(ground);
                    ground.force();
                }))
                .thenWaitUntil(ground::loaded)
                .thenIdle(60)
                .thenExecute(site.step(() -> back.run(site, ground, key[0])))
                .thenExecute(site::close).thenSucceed();
    }

    /** Retirée dans le lot qui l'a perdue, une épave laisse aussi son engin. */
    @GameTest(template = "empty", batch = "wreck_removed", timeoutTicks = 400)
    public static void aVesselWreckedAndRemovedInOneBatchLeavesItsCraft(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_removed");
        Manned craft = Manned.flying(site);
        helper.startSequence()
                .thenWaitUntil(craft::embodied)
                .thenExecute(site.step(() -> {
                    craft.board();
                    TestDrone drone = craft.drone();
                    site.space.vessels().travel(craft.id, MOON);
                    site.batch(() -> {
                        site.space.vessels().wreck(craft.id);
                        site.space.vessels().remove(craft.id);
                    });
                    site.check(!site.exists(craft.ref), "it was not removed");
                    site.check(drone.valid(), "the craft of a removed wreck was removed");
                    site.same(Set.of(), drone.holds, "what still holds its craft");
                    site.same(List.of(craft.member.getUUID()), craft.got, "who got off");
                    site.check(!TestDeclarations.REMOVED.contains(craft.id), "its provider was told to remove its body");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** L'engin libre d'une épave, tué en jeu : la réparation en fait un neuf, tout de suite. */
    @GameTest(template = "empty", batch = "wreck_killed", timeoutTicks = 800)
    public static void aCraftKilledMeanwhileIsReplacedByANewOne(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site site = new Site(helper, "wreck_killed");
        AxionBodyGameTests.Site ground = ground(site, 102);
        UUID[] key = new UUID[1];
        int[] losses = new int[1];
        site.listen(VesselBodyLostEvent.class, event -> losses[0] += event.vessel().id().equals(ground.id) ? 1 : 0);
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> ground.land(TestDeclarations.CRAFT)))
                .thenWaitUntil(ground::embodied)
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    key[0] = ground.body().key().orElseThrow();
                    ground.vessels.wreck(ground.id);
                    site.check(craft(key[0]).isPresent(), "its craft went with it");
                    ground.level.getEntity(key[0]).kill();
                }))
                .thenWaitUntil(() -> helper.assertTrue(ground.vessel().bodyKey().isEmpty(),
                        "the wreck still names a craft that was killed"))
                .thenExecute(site.step(() -> {
                    site.check(ground.vessel().wrecked(), "no wreck any more");
                    site.same(1, losses[0], "times its loss was told");
                    ground.vessels.repair(ground.id);
                    UUID now = ground.vessels.bodyOf(ground.id).flatMap(VesselBody::key).orElse(key[0]);
                    site.check(!now.equals(key[0]), "no new craft");
                }))
                .thenIdle(20)
                .thenExecute(site.step(() -> site.same(1, ground.crafts().size(), "crafts of the vessel")))
                .thenExecute(site::close).thenSucceed();
    }

    /** Un redémarrage entre la perte et la réparation ne perd ni l'engin, ni le lien. */
    @GameTest(template = "empty", batch = "wreck_restart", timeoutTicks = 800)
    public static void aRestartBetweenTheLossAndTheRepairLosesNothing(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site site = new Site(helper, "wreck_restart");
        AxionBodyGameTests.Site ground = ground(site, 103);
        UUID[] id = new UUID[1];
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> ground.land(TestDeclarations.CRAFT)))
                .thenWaitUntil(ground::embodied)
                .thenIdle(20)
                .thenExecute(site.step(() -> {
                    id[0] = ground.id;
                    key[0] = ground.body().key().orElseThrow();
                    ground.vessels.wreck(id[0]);
                    SpaceServer.get().restartVessels();
                    // Celui du coin est l'ancien : il ne connaît plus que le passé.
                    ground.id = null;
                    site.left.add(() -> vessels(helper).remove(id[0]));
                    Vessel vessel = vessels(helper).get(id[0]).orElseThrow();
                    site.check(vessel.wrecked(), "no wreck any more");
                    site.same(Optional.of(key[0]), vessel.bodyKey(), "the craft it knows");
                }))
                .thenIdle(20)
                .thenExecute(site.step(() -> {
                    site.check(craft(key[0]).isPresent() && vessels(helper).bodyOf(id[0]).isEmpty(), "its craft");
                    vessels(helper).repair(id[0]);
                    site.same(Optional.of(key[0]), vessels(helper).bodyOf(id[0]).flatMap(VesselBody::key), "its body once repaired");
                    vessels(helper).wreck(id[0]);
                    vessels(helper).repair(id[0]);
                    SpaceServer.get().restartVessels();
                }))
                .thenIdle(20)
                .thenExecute(site.step(() -> site.same(Optional.of(key[0]),
                        vessels(helper).bodyOf(id[0]).flatMap(VesselBody::key), "its body after a second restart")))
                .thenExecute(site::close).thenSucceed();
    }

    private static VesselService vessels(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer()).vessels();
    }

    /** L'épave a dérivé, ou quelqu'un a mené son engin ailleurs : réparé, le véhicule est là où est l'engin. */
    @GameTest(template = "empty", batch = "wreck_where", timeoutTicks = 400)
    public static void aRepairedVesselIsWhereItsCraftIs(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_where");
        AxionBodyGameTests.Site ground = ground(site, 104);
        FlightGameTests.Sky sky = sky(site, 22);
        WorldPos[] above = new WorldPos[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    VesselService vessels = ground.vessels;
                    ground.land(TestDrone.KEPT);
                    TestDrone drone = sky.drone(ground.id);
                    vessels.wreck(ground.id);
                    vessels.release(ground.id, site.fixed(7, 0, 0));
                    vessels.repair(ground.id);
                    where(site, ground, drone, ground.at(0));
                    vessels.wreck(ground.id);
                    drone.location = ground.at(8);
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    TestDrone drone = sky.drone(ground.id);
                    ground.vessels.repair(ground.id);
                    where(site, ground, drone, ground.at(8));
                    UUID other = sky.craft(TestDrone.KEPT);
                    sky.fly(other, sky.offset(0));
                    above[0] = new WorldPos(ZONE, sky.state(other).at().position().plus(new Vec3d(0, 0, 40)),
                            drone.location().orientation());
                    ground.vessels.wreck(ground.id);
                    drone.location = above[0];
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    TestDrone drone = sky.drone(ground.id);
                    ground.vessels.repair(ground.id);
                    site.same(Optional.<VesselBody>of(drone), ground.vessels.bodyOf(ground.id), "its body in space");
                    site.check(ground.vessel().state() instanceof VesselState.Free, "a craft in space, its vessel is "
                            + ground.vessel().state());
                    site.same(Set.of(PASSAGE), drone.holds, "what holds the craft of a vessel that does not fly");
                    site.same(above[0], drone.location(), "where its craft is");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    private static void where(Site site, AxionBodyGameTests.Site ground, TestDrone drone, WorldPos at) {
        site.same(Optional.<VesselBody>of(drone), ground.vessels.bodyOf(ground.id), "its body");
        site.same(new VesselState.Landed(HOME, Surface.MAIN, at), ground.vessel().state(), "where it is");
        site.same(at, drone.location(), "where its craft is");
        site.same(Set.of(), drone.holds, "what holds its craft");
    }

    /** Le corps d'un mod : dit détruit, il est remplacé tout de suite ; introuvable, après l'avoir cherché, sans rien demander. */
    @GameTest(template = "empty", batch = "wreck_mod_body", timeoutTicks = 800)
    public static void aBodyThatIsNoLongerThereIsReplaced(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_mod_body");
        AxionBodyGameTests.Site ground = ground(site, 105);
        int[] missing = new int[1];
        List<BodyCause> told = attached(site, () -> ground.id);
        site.listen(VesselBodyMissingEvent.class, event -> missing[0] += event.vessel().id().equals(ground.id) ? 1 : 0);
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> ground.land(TestDrone.KEPT)))
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(ground.id);
                    drone.release();
                    site.check(ground.vessels.bodyDestroyed(ground.id).wrecked(), "not a wreck");
                    ground.vessels.repair(ground.id);
                    site.check(ground.vessels.bodyOf(ground.id).filter(body -> body != drone).isPresent(),
                            "no new body at once for one a mod said destroyed");
                }))
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    TestDrone drone = TestDrone.CRAFTS.get(ground.id);
                    ground.vessels.wreck(ground.id);
                    drone.release();
                    ground.vessels.repair(ground.id);
                    site.check(ground.vessels.bodyOf(ground.id).isEmpty() && !ground.vessel().wrecked(),
                            "a body not found was replaced before it was looked for");
                }))
                .thenWaitUntil(() -> helper.assertTrue(ground.vessels.bodyOf(ground.id).isPresent(), "no body at all"))
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    site.same(3L, made(ground.id), "bodies made");
                    site.same(0, missing[0], "times it was told missing");
                    site.same(List.of(BodyCause.CREATED, BodyCause.REPLACED, BodyCause.REPLACED), told, "the bodies that were told");
                }))
                .thenExecute(site::close).thenSucceed();
    }
}
