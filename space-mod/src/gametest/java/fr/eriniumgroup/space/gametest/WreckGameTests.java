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
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.Embodiment;
import fr.eriniumgroup.space.core.fleet.Fleet;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.gametest.IntegrityGameTests.Manned;
import fr.eriniumgroup.space.gametest.IntegrityGameTests.Site;
import fr.eriniumgroup.space.server.Fleets;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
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
        List<UUID> crafts = new ArrayList<>();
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
                    ground.crafts().forEach(craft -> crafts.add(craft.id()));
                    ground.unforce();
                }))
                .thenWaitUntil(() -> ground.gone(crafts.toArray(UUID[]::new)))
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
                    site.check(ground.vessels.bodyDestroyed(ground.id, null) && ground.vessel().wrecked(), "not a wreck");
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

    // Une fois que plus aucune fiche ne parle de l'engin

    /** La place où un véhicule de plus est mis dans la zone de vol, à cet instant. */
    private static WorldPos cell(FlightGameTests.Sky sky) {
        UUID next = sky.craft(TestDrone.KEPT);
        sky.fly(next, sky.offset(900_000));
        WorldPos at = sky.state(next).at();
        sky.vessels.remove(next);
        return at;
    }

    /** {@return la place d'un véhicule de plus, qui n'est pas là où est cet engin} */
    private static WorldPos apart(Site site, FlightGameTests.Sky sky, WorldPos craft, String when) {
        WorldPos at = cell(sky);
        double away = at.position().minus(craft.position()).length();
        site.check(away > 1000, when + ", a vessel was put " + away + " blocks from the craft of a wreck");
        return at;
    }

    /** Un véhicule en vol qui reste dans la première case libre. */
    private static void fill(FlightGameTests.Sky sky) {
        sky.fly(sky.craft(TestDrone.KEPT), sky.offset(300_000));
    }

    /**
     * La fiche d'une épave retirée, son engin reste : il tient sa case, celle où il va ensuite, et la tient encore après un
     * redémarrage. Dit détruit, il la rend.
     */
    @GameTest(template = "empty", batch = "wreck_cell_removed", timeoutTicks = 600)
    public static void theCraftOfARemovedWreckKeepsItsCell(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_cell_removed");
        FlightGameTests.Sky sky = sky(site, 22);
        UUID first = sky.craft(TestDrone.KEPT);
        sky.fly(first, sky.offset(0));
        TestDrone[] drone = new TestDrone[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(first), "no body yet"))
                .thenExecute(site.step(() -> {
                    site.stopTime();
                    sky.vessels.travel(first, MOON);
                }))
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    drone[0] = sky.drone(first);
                    sky.vessels.wreck(first);
                    sky.vessels.remove(first);
                    drone[0].location = apart(site, sky, drone[0].location(), "once the wreck is removed");
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    fill(sky);
                    apart(site, sky, drone[0].location(), "once its craft has moved");
                    SpaceServer.get().restartVessels();
                    FlightGameTests.Sky after = sky(site, 22);
                    fill(after);
                    apart(site, after, drone[0].location(), "after a restart");
                    site.check(!after.vessels.bodyDestroyed(first, null), "a vessel that is no more was made a wreck");
                    site.near(drone[0].location().position(), cell(after).position(), "the place its craft had, once destroyed");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** La même chose d'un engin d'AxionEngine, que le moteur voit bouger et mourir de lui-même. */
    @GameTest(template = "empty", batch = "wreck_cell_engine", timeoutTicks = 1200)
    public static void theCraftOfTheEngineKeepsItsCellUntilItIsDestroyed(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site site = new Site(helper, "wreck_cell_engine");
        FlightGameTests.Sky sky = sky(site, 22);
        UUID first = sky.craft(TestDeclarations.CRAFT);
        sky.fly(first, sky.offset(0));
        UUID[] key = new UUID[1];
        WorldPos[] at = new WorldPos[1];
        FlightGameTests.Sky[] after = new FlightGameTests.Sky[1];
        helper.startSequence()
                .thenWaitUntil(() -> sky.ready(first))
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    site.stopTime();
                    key[0] = sky.body(first).key().orElseThrow();
                    at[0] = sky.body(first).location();
                    sky.vessels.wreck(first);
                    sky.vessels.remove(first);
                    apart(site, sky, at[0], "once the wreck is removed");
                    // Le ciel d'un essai neuf est vide : l'engin en sort le temps de le refaire.
                    SpaceServer.get().restartVessels();
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    site.check(craft(key[0]).isPresent(), "the craft of a removed wreck is gone");
                    VesselService vessels = vessels(helper);
                    UUID next = vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME)).create().id();
                    site.left.add(() -> vessels(helper).remove(next));
                    vessels.fly(next, Ref.body(HOME), sky.offset(900_000));
                    double away = ((VesselState.Flying) vessels.get(next).orElseThrow().state()).at().position()
                            .minus(at[0].position()).length();
                    site.check(away > 1000, "after a restart, a vessel was put " + away + " blocks from the craft of a wreck");
                    vessels.remove(next);
                    craft(key[0]).orElseThrow().entity().kill();
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    site.check(craft(key[0]).isEmpty(), "it was not destroyed");
                    after[0] = sky(site, 22);
                    site.check(cell(after[0]).position().minus(at[0].position()).length() < 1000,
                            "the place of a craft that was destroyed is still taken");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Fait d'un engin laissé par une épave le corps d'un autre véhicule, d'un fournisseur de mod. */
    private static UUID taken(Site site, AxionBodyGameTests.Site ground, UUID key) {
        UUID taker = ground.vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME)).create().id();
        site.left.add(() -> ground.vessels.remove(taker));
        TestDrone body = TestDrone.keyed(ground.at(0));
        body.key = key;
        TestDrone.GIVEN.put(taker, body);
        ground.vessels.land(taker, HOME, Surface.MAIN, ground.at(0));
        site.same(Optional.<VesselBody>of(body), ground.vessels.bodyOf(taker), "the body of the one that took it");
        return taker;
    }

    private static void another(Site site, AxionBodyGameTests.Site ground, UUID key) {
        site.check(ground.vessels.bodyOf(ground.id).flatMap(VesselBody::key).filter(own -> !own.equals(key)).isPresent(),
                "not a body of its own: " + ground.vessels.bodyOf(ground.id).flatMap(VesselBody::key));
    }

    /** Pris à une épave par un autre véhicule, puis laissé par lui, un engin n'est à personne : il reste, et libre. */
    @GameTest(template = "empty", batch = "wreck_left_twice", timeoutTicks = 2000)
    public static void aCraftLeftByTheOneThatTookItStays(GameTestHelper helper) {
        UUID[] taker = new UUID[1];
        unloaded(helper, 107, (site, ground, key) -> {
            ground.body().moveTo(ground.at(12), false);
            ground.vessels.wreck(ground.id);
            taker[0] = taken(site, ground, key);
            ground.vessels.repair(ground.id);
            another(site, ground, key);
        }, ground -> {
            ground.vessels.wreck(taker[0]);
            ground.vessels.remove(taker[0]);
        }, (site, ground, key) -> {
            site.check(craft(key).isPresent(), "the craft was removed from the world, with what it carries");
            site.same(List.of(), causes(key), "what holds a craft that is nobody's");
            another(site, ground, key);
            craft(key).orElseThrow().remove();
        });
    }

    /** Dit détruit à tort par un mod, puis remplacé, un engin qui revient est retenu : il n'est pas effacé. */
    @GameTest(template = "empty", batch = "wreck_not_destroyed", timeoutTicks = 2000)
    public static void aCraftWronglySaidDestroyedIsHeld(GameTestHelper helper) {
        unloaded(helper, 108, (site, ground, key) -> {
            ground.body().moveTo(ground.at(12), false);
            site.check(ground.vessels.bodyDestroyed(ground.id, key) && ground.vessel().wrecked(), "not a wreck");
            ground.vessels.repair(ground.id);
            another(site, ground, key);
        }, ground -> {
        }, (site, ground, key) -> {
            site.check(craft(key).isPresent(), "the craft was removed from the world, with what it carries");
            site.same(List.of("eriniumspace:duplicate"), causes(key).stream().filter(cause -> cause.endsWith("duplicate")).toList(),
                    "what holds a craft nobody is sure of");
            another(site, ground, key);
            craft(key).orElseThrow().remove();
        });
    }

    // Ce qui ne reviendra pas

    /** Une réparation qui attend son engin l'attend encore après un redémarrage : sans engin, elle en donne un neuf. */
    @GameTest(template = "empty", batch = "wreck_repair_restart", timeoutTicks = 800)
    public static void aRepairThatWaitsSurvivesARestart(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_repair_restart");
        AxionBodyGameTests.Site ground = ground(site, 109);
        UUID[] id = new UUID[1];
        int[] missing = new int[1];
        site.listen(VesselBodyMissingEvent.class, event -> missing[0] += event.vessel().id().equals(id[0]) ? 1 : 0);
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> ground.land(TestDrone.KEPT)))
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    id[0] = ground.id;
                    ground.vessels.wreck(id[0]);
                    TestDrone.CRAFTS.get(id[0]).release();
                    ground.vessels.repair(id[0]);
                    SpaceServer.get().restartVessels();
                    ground.id = null;
                    site.left.add(() -> vessels(helper).remove(id[0]));
                }))
                .thenIdle(160)
                .thenExecute(site.step(() -> {
                    site.same(0, missing[0], "times its body was told missing");
                    site.check(vessels(helper).bodyOf(id[0]).isPresent(), "no body at all");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    private static final Id GONE = new Id(EriniumSpace.ID, "nobody_declares_it");

    /** L'engin d'un véhicule posé, changé en ce que dirait une fiche relue sans un mod. */
    private static void without(GameTestHelper helper, int number, boolean wreck, UnaryOperator<Embodiment> change) {
        Site site = new Site(helper, "wreck_without_" + number);
        AxionBodyGameTests.Site ground = ground(site, number);
        UUID[] id = new UUID[1];
        int[] missing = new int[1];
        List<BodyCause> told = attached(site, () -> id[0]);
        site.listen(VesselBodyMissingEvent.class, event -> missing[0] += event.vessel().id().equals(id[0]) ? 1 : 0);
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> ground.land(TestDrone.KEPT)))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    id[0] = ground.id;
                    TestDrone.CRAFTS.get(id[0]).release();
                    if (wreck) {
                        ground.vessels.wreck(id[0]);
                    }
                    Fleets.rewrite(id[0], vessel -> vessel.withBody(change.apply(vessel.embodiment())));
                    ground.id = null;
                    site.left.add(() -> vessels(helper).remove(id[0]));
                    told.clear();
                    vessels(helper).repair(id[0]);
                    site.check(vessels(helper).bodyOf(id[0]).isEmpty(), "replaced before anything could come back");
                }))
                .thenIdle(60)
                .thenExecute(site.step(() -> site.check(vessels(helper).bodyOf(id[0]).isEmpty(),
                        "replaced before anything had the time to come back")))
                .thenIdle(80)
                .thenExecute(site.step(() -> {
                    site.check(vessels(helper).bodyOf(id[0]).isPresent(), "it waits for ever for a craft that cannot come back");
                    site.same(List.of(BodyCause.REPLACED), told, "the bodies that were told");
                    site.same(0, missing[0], "times its body was told missing");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** L'engin d'une épave est dans un monde qui n'existe plus : elle en reçoit un neuf. */
    @GameTest(template = "empty", batch = "wreck_world_gone", timeoutTicks = 800)
    public static void aWreckWhoseWorldIsGoneGetsANewBody(GameTestHelper helper) {
        without(helper, 110, true, link -> new Embodiment(link.provider(), UUID.randomUUID(), new WorldPos(GONE,
                link.at().position(), link.at().orientation()), true));
    }

    /** Le mod qui faisait le corps d'une épave n'est plus là : un autre fournisseur lui en fait un. */
    @GameTest(template = "empty", batch = "wreck_provider_gone", timeoutTicks = 800)
    public static void aWreckWhoseProviderIsGoneGetsANewBody(GameTestHelper helper) {
        without(helper, 111, true, link -> new Embodiment(GONE, UUID.randomUUID(), link.at(), true));
    }

    /** De même d'un véhicule sain qu'un mod répare : c'est le demander. */
    @GameTest(template = "empty", batch = "vessel_world_gone", timeoutTicks = 800)
    public static void aVesselWhoseWorldIsGoneGetsANewBodyOnceRepaired(GameTestHelper helper) {
        without(helper, 112, false, link -> new Embodiment(link.provider(), UUID.randomUUID(), new WorldPos(GONE,
                link.at().position(), link.at().orientation()), false));
    }

    /**
     * Un monde qui n'est pas encore là n'est pas un monde disparu : celui d'un autre mod, ouvert un peu plus tard, rend son
     * engin ; et l'on attend celui que le moteur a fermé aussi longtemps qu'il le faut.
     */
    @GameTest(template = "empty", batch = "wreck_world_later", timeoutTicks = 1600)
    public static void aWorldThatOpensLaterGivesTheCraftBack(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_world_later");
        AxionBodyGameTests.Site ground = ground(site, 113);
        MinecraftServer server = helper.getLevel().getServer();
        ResourceKey<Level> others = Worlds.key("wreck_later_" + ++worlds);
        ResourceKey<Level> ours = Worlds.key("wreck_later_" + ++worlds);
        UUID[] id = new UUID[1];
        TestDrone[] drone = new TestDrone[1];
        List<CompletableFuture<?>> asked = new ArrayList<>();
        Consumer<ResourceKey<Level>> repaired = key -> {
            drone[0].location = new WorldPos(Id.parse(key.location().toString()), new Vec3d(0, 100, 0),
                    Quat.IDENTITY);
            vessels(helper).wreck(id[0]);
            Fleets.rewrite(id[0], vessel -> vessel.withBody(new Embodiment(TestDrone.KEPT, null, drone[0].location, true)));
            vessels(helper).repair(id[0]);
        };
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    ground.land(TestDrone.KEPT);
                    id[0] = ground.id;
                    drone[0] = TestDrone.CRAFTS.get(id[0]);
                    ground.id = null;
                    site.left.add(() -> vessels(helper).remove(id[0]));
                    repaired.accept(others);
                }))
                .thenIdle(50)
                .thenExecute(site.step(() -> {
                    site.check(vessels(helper).bodyOf(id[0]).isEmpty(), "replaced before its world could open");
                    ServerLevel opened = Worlds.create(server, others, DimensionGameTests.sky(helper), 1);
                    site.left.add(() -> Worlds.close(server, opened));
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    site.same(Optional.<VesselBody>of(drone[0]), vessels(helper).bodyOf(id[0]), "its craft, once its world is open");
                    asked.add(site.space.dimensions().create(ours, DimensionGameTests.sky(helper), 1));
                }))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked.get(0), "the creation"))
                .thenExecute(site.step(() -> asked.add(site.space.dimensions().unload(ours))))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked.get(1), "the closing"))
                .thenExecute(site.step(() -> {
                    site.check(server.getLevel(ours) == null, "the world is still open");
                    repaired.accept(ours);
                }))
                .thenIdle(220)
                .thenExecute(site.step(() -> {
                    site.check(vessels(helper).bodyOf(id[0]).isEmpty(), "replaced while its world was only closed");
                    asked.add(site.space.dimensions().load(ours));
                }))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked.get(2), "the opening"))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    site.same(Optional.<VesselBody>of(drone[0]), vessels(helper).bodyOf(id[0]), "its craft, once its world is open again");
                    site.same(1L, made(id[0]), "bodies made");
                    vessels(helper).remove(id[0]);
                    asked.add(site.space.dimensions().remove(ours));
                }))
                .thenWaitUntil(() -> DimensionGameTests.done(helper, asked.get(3), "the removal"))
                .thenExecute(site::close).thenSucceed();
    }

    private static int worlds;

    /** Combien de temps on cherche un corps avant de le remplacer est un réglage ; à zéro, on le cherche sans fin. */
    @GameTest(template = "empty", batch = "wreck_search", timeoutTicks = 800)
    public static void howLongABodyIsLookedForIsASetting(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_search");
        AxionBodyGameTests.Site ground = ground(site, 114);
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    Settings.hold(SpaceConfig.BODY_SEARCH_TICKS, 0);
                    ground.land(TestDrone.KEPT);
                }))
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    ground.vessels.wreck(ground.id);
                    TestDrone.CRAFTS.get(ground.id).release();
                    ground.vessels.repair(ground.id);
                }))
                .thenIdle(160)
                .thenExecute(site.step(() -> {
                    site.check(ground.vessels.bodyOf(ground.id).isEmpty(), "replaced, and it was to be looked for without end");
                    Settings.hold(SpaceConfig.BODY_SEARCH_TICKS, 20);
                }))
                .thenIdle(50)
                .thenExecute(site.step(() -> site.check(ground.vessels.bodyOf(ground.id).isPresent(),
                        "not replaced, and it was to be looked for during twenty ticks")))
                .thenExecute(site::close).thenSucceed();
    }

    // Ce qui date

    /** Dérouté en route, un véhicule dont le corps n'est qu'une image tient toujours sa case. */
    @GameTest(template = "empty", batch = "wreck_redirected", timeoutTicks = 1200)
    public static void aVesselRedirectedOnItsWayKeepsItsCell(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_redirected");
        AxionBodyGameTests.Site ground = ground(site, 115);
        FlightGameTests.Sky sky = sky(site, 22);
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    site.stopTime();
                    ground.land(TestDrone.CREWED);
                    sky.vessels.travel(ground.id, MOON);
                }))
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.get(ground.id).location().dimension().equals(ZONE),
                        "its body is not on its way yet"))
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    sky.vessels.redirect(ground.id, Destination.orbit(HOME));
                    site.check(ground.vessel().state() instanceof VesselState.Travelling, "not on its way any more");
                    WorldPos craft = TestDrone.CRAFTS.get(ground.id).location();
                    double away = cell(sky).position().minus(craft.position()).length();
                    site.check(away > 1000, "a vessel was put " + away + " blocks from one that was redirected");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Ce qu'un écouteur change pendant que le moteur passe les corps en revue n'est pas défait par la suite de la revue. */
    @GameTest(template = "empty", batch = "wreck_review", timeoutTicks = 800)
    public static void whatAListenerChangesWhileTheBodiesAreLookedAtIsKept(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_review");
        AxionBodyGameTests.Site ground = ground(site, 116);
        UUID[] later = new UUID[2];
        boolean[] heard = new boolean[1];
        Consumer<UUID> move = id -> {
            TestDrone drone = TestDrone.CRAFTS.get(id);
            drone.location = new WorldPos(OVERWORLD, drone.location.position().plus(new Vec3d(0.5, 0, 0)),
                    drone.location.orientation());
        };
        site.listen(VesselBodyMissingEvent.class, event -> {
            if (event.vessel().id().equals(ground.id)) {
                heard[0] = true;
                ground.vessels.repair(later[0]);
                ground.vessels.rename(later[1], Label.literal("renamed"));
                move.accept(later[0]);
                move.accept(later[1]);
            }
        });
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    // Dans l'ordre de leur création : celui dont le corps manque est vu le premier.
                    ground.land(TestDrone.KEPT);
                    for (int i = 0; i < 2; i++) {
                        later[i] = ground.landAt(TestDrone.KEPT, 10 + 10 * i);
                        UUID id = later[i];
                        site.left.add(() -> ground.vessels.remove(id));
                    }
                }))
                .thenIdle(3)
                .thenExecute(site.step(() -> {
                    ground.vessels.wreck(later[0]);
                    TestDrone.CRAFTS.get(ground.id).release();
                }))
                .thenWaitUntil(() -> helper.assertTrue(heard[0], "its body is not missed yet"))
                .thenIdle(2)
                .thenExecute(site.step(() -> {
                    site.check(!ground.vessels.get(later[0]).orElseThrow().wrecked(), "a wreck again: its repair is lost");
                    site.same(Optional.<VesselBody>of(TestDrone.CRAFTS.get(later[0])), ground.vessels.bodyOf(later[0]), "its body");
                    site.same(Label.literal("renamed"), ground.vessels.get(later[1]).orElseThrow().name(), "the name it was given");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Un corps détruit ne fait une épave que du véhicule à qui il est encore. */
    @GameTest(template = "empty", batch = "wreck_whose_body", timeoutTicks = 400)
    public static void onlyTheVesselABodyBelongsToIsLostWithIt(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_whose_body");
        AxionBodyGameTests.Site ground = ground(site, 117);
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    VesselService vessels = ground.vessels;
                    ground.floor();
                    UUID first = vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME)).create().id();
                    UUID taker = vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME)).create().id();
                    UUID image = vessels.request(TestDrone.TYPE).at(Destination.orbit(HOME)).create().id();
                    site.left.add(() -> List.of(first, taker, image).forEach(vessels::remove));
                    TestDrone old = TestDrone.keyed(ground.at(0));
                    for (UUID id : List.of(first, taker)) {
                        TestDrone.GIVEN.put(id, old);
                        vessels.land(id, HOME, Surface.MAIN, ground.at(0));
                        site.same(Optional.<VesselBody>of(old), vessels.bodyOf(id), "its craft");
                        if (id.equals(first)) {
                            vessels.wreck(id);
                        }
                    }
                    vessels.repair(first);
                    site.check(!vessels.bodyDestroyed(first, old.key), "the craft another has taken was said to be its own");
                    site.check(!vessels.get(first).orElseThrow().wrecked(), "a wreck, and it has another body");
                    site.check(!vessels.get(taker).orElseThrow().wrecked(), "the other is a wreck too");
                    site.check(!vessels.bodyDestroyed(taker, UUID.randomUUID()), "a body nobody knows was said to be its own");
                    site.check(!vessels.bodyDestroyed(taker, null), "a body without a key was said to be its own");
                    site.check(vessels.bodyDestroyed(taker, old.key) && vessels.get(taker).orElseThrow().wrecked(),
                            "its own body is destroyed, and it is no wreck");
                    site.check(!vessels.bodyDestroyed(taker, old.key), "destroyed twice");
                    site.check(vessels.bodyDestroyed(first, null) && vessels.get(first).orElseThrow().wrecked(),
                            "its new body, without a key, is destroyed, and it is no wreck");
                    vessels.land(image, HOME, Surface.MAIN, ground.at(4));
                    site.check(!vessels.bodyDestroyed(image, old.key), "the image of a body said to be another");
                    site.check(vessels.bodyDestroyed(image, null) && vessels.get(image).orElseThrow().wrecked(),
                            "a body that does not last is destroyed, and it is no wreck");
                    vessels.remove(first);
                    site.check(!vessels.bodyDestroyed(first, null), "a vessel that is no more was made a wreck");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /**
     * L'engin d'une épave dans deux mondes, après un arrêt brutal entre la sauvegarde de l'un et celle de l'autre : celui qui
     * n'est pas où l'épave l'a laissé est immobilisé, et sa destruction n'est pas celle de l'engin.
     */
    @GameTest(template = "empty", batch = "wreck_twins", timeoutTicks = 800)
    public static void aSecondCopyOfTheCraftOfAWreckIsHeld(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site site = new Site(helper, "wreck_twins");
        AxionBodyGameTests.Site ground = ground(site, 118);
        FlightGameTests.Sky sky = sky(site, 22);
        Chunks.Await wait = new Chunks.Await(helper);
        BlockPos elsewhere = new BlockPos(8, 128, 8);
        UUID[] key = new UUID[1];
        Entity[] copy = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    ground.land(TestDeclarations.CRAFT);
                    sky.level.setChunkForced(0, 0, true);
                    site.left.add(() -> sky.level.setChunkForced(0, 0, false));
                }))
                .thenWaitUntil(ground::embodied)
                .thenWaitUntil(() -> wait.until(sky.level, List.of(elsewhere)))
                .thenIdle(20)
                .thenExecute(site.step(() -> {
                    key[0] = ground.body().key().orElseThrow();
                    ground.vessels.wreck(ground.id);
                    CompoundTag tag = new CompoundTag();
                    craft(key[0]).orElseThrow().entity().save(tag);
                    copy[0] = EntityType.loadEntityRecursive(tag, sky.level, entity -> {
                        entity.moveTo(elsewhere.getX(), elsewhere.getY(), elsewhere.getZ());
                        return entity;
                    });
                    site.check(copy[0] != null, "no copy");
                    site.left.add(copy[0]::discard);
                    // Comme relu du disque, et non apparu en jeu.
                    sky.level.addLegacyChunkEntities(Stream.of(copy[0]));
                }))
                .thenIdle(20)
                .thenExecute(site.step(() -> {
                    site.same(List.of("eriniumspace:duplicate"), held(copy[0]), "what holds the second copy");
                    site.same(List.of(), held(ground.level.getEntity(key[0])), "what holds the craft the wreck left");
                    copy[0].discard();
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    site.same(Optional.of(key[0]), ground.vessel().bodyKey(), "the craft the wreck knows, once the copy is destroyed");
                    ground.vessels.repair(ground.id);
                    site.same(Optional.of(OVERWORLD), ground.vessels.bodyOf(ground.id).map(body -> body.location().dimension()),
                            "where its body is once it is repaired");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    private static List<String> held(Entity craft) {
        return AxionApi.get().assemblies().byEntity(craft).map(Assembly::freezeCauses)
                .orElseThrow(() -> new GameTestAssertException("no craft: " + craft));
    }

    /** Des épaves qui s'accumulent ne font pas demander à chacune le rang de tous les fournisseurs. */
    @GameTest(template = "empty", batch = "wreck_ranks", timeoutTicks = 400)
    public static void theProvidersAreRankedOnceATickAtMost(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_ranks");
        List<UUID> made = new ArrayList<>();
        int[] start = new int[1];
        helper.startSequence()
                .thenExecute(site.step(() -> {
                    Fleet fleet = Fleets.kept();
                    for (int i = 0; i < 20; i++) {
                        FleetVessel wreck = FleetVessel.create(UUID.randomUUID(), TestDrone.KEPT, null, Label.literal("wreck"),
                                new VesselState.Free(site.fixed(i, 0, 0)), new Blob(0, new byte[0]))
                                .withBody(new Embodiment(TestDrone.KEPT, UUID.randomUUID(), new WorldPos(OVERWORLD,
                                        new Vec3d(200_000 + i, 100, 0), Quat.IDENTITY), true));
                        fleet.add(wreck, -1);
                        made.add(wreck.id());
                    }
                    SpaceServer.get().restartVessels();
                    site.left.add(() -> made.forEach(vessels(helper)::remove));
                    TestDrone.ranked = 0;
                    start[0] = helper.getLevel().getServer().getTickCount();
                }))
                .thenIdle(40)
                .thenExecute(site.step(() -> {
                    int ticks = helper.getLevel().getServer().getTickCount() - start[0] + 1;
                    site.check(TestDrone.ranked <= ticks, "in " + ticks + " ticks, a provider was asked " + TestDrone.ranked
                            + " times for its rank");
                }))
                .thenExecute(site::close).thenSucceed();
    }
}
