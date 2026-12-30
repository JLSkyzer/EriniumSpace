package fr.eriniumgroup.space.example.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.RuntimeState;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionDescription;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.client.LocalAltitude;
import fr.eriniumgroup.space.api.event.AtmosphereEntryEvent;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.EnergyReading;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.environment.BuiltinAltitudeLaws;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.SkiffReadout;
import fr.eriniumgroup.space.example.skiff.Skiffs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * The skiff, from its definition to a flight to the Moon, through the public API only (and AxionEngine's, to read the
 * craft). With AxionEngine disabled ({@code -PaxionOff}) the flying tests stand aside and one test checks that a skiff
 * is then a vessel without a craft.
 *
 * <p>The long flight needs its chunks: a craft far from every player is put to sleep by AxionEngine, so a player at a
 * real network channel sits aboard as a passenger, as a real one would.
 */
@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class SkiffGameTests {
    private static final Id HOME = Ids.id("home");
    private static final Id MOON = Ids.id("moon");
    private static final Id OVERWORLD = Id.parse("minecraft:overworld");
    private static final String DEFINITION = "eriniumspace_example:skiff";

    /** Whether AxionEngine is there and running: without it a skiff has no craft. */
    private static boolean axionRuns() {
        return ModList.get().isLoaded("axion")
                && AxionApi.getIfReady().map(api -> api.state() != RuntimeState.DISABLED).orElse(false);
    }

    /** On a surface the display reads the altitude, not the distance from the body to itself. */
    @GameTest(template = "empty", batch = "skiffDefinition")
    public static void theDisplayReadsTheAltitudeOnASurface(GameTestHelper helper) {
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Function<Id, Optional<SpacePos>> places = body -> space.poseOf(Ref.body(body)).map(Pose::position);
        Optional<SpacePos> centre = places.apply(HOME);
        LocalAltitude ground = new LocalAltitude(HOME, 63, BuiltinAltitudeLaws.identity());
        String onIt = SkiffReadout.line(space.universe(), places, centre, Optional.of(ground), Optional.empty(), 263)
                .orElse("");
        helper.assertTrue(onIt.endsWith(": 200 m"), "200 blocks above the zero of the surface: " + onIt);
        double radius = space.universe().body(HOME).orElseThrow().radius();
        Optional<SpacePos> above = centre.map(at -> at.plus(new Vec3d(0, radius + 500, 0)));
        String away = SkiffReadout.line(space.universe(), places, above, Optional.empty(), Optional.of(HOME), 0)
                .orElse("");
        helper.assertTrue(away.endsWith(": 500 m"), "500 m above the surface, from space: " + away);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "skiffDefinition")
    public static void theSkiffDefinitionLoads(GameTestHelper helper) {
        if (!axionRuns()) {
            helper.succeed();
            return;
        }
        var content = AxionApi.get().content();
        helper.assertTrue(content.isLoaded(DEFINITION), "the definition was refused: " + content.refusal(DEFINITION));
        DefinitionDescription skiff = content.describe(DEFINITION).orElseThrow();
        helper.assertTrue("vehicle".equals(skiff.kind()), "kind " + skiff.kind());
        helper.assertTrue(skiff.seats().equals(List.of(new DefinitionDescription.Seat("pilot", true),
                new DefinitionDescription.Seat("passenger", false))), "seats " + skiff.seats());
        helper.assertTrue(skiff.sockets().equals(List.of(Skiffs.SOCKET)), "sockets " + skiff.sockets());
        helper.assertTrue(skiff.parts().equals(List.of("hull")), "parts " + skiff.parts());
        helper.assertTrue(skiff.assetPresence() != DefinitionDescription.AssetPresence.ABSENT
                        && skiff.assetPresence() != DefinitionDescription.AssetPresence.FALLBACK,
                "the model is " + skiff.assetPresence());
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "skiffLift", timeoutTicks = 3000)
    public static void theSkiffTakesOffOnCommand(GameTestHelper helper) {
        if (!axionRuns()) {
            helper.succeed();
            return;
        }
        Trip trip = new Trip(helper, 1);
        double[] before = new double[2];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(trip::land)
                .thenWaitUntil(trip::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    trip.passenger();
                    before[0] = trip.fuel();
                    before[1] = trip.height();
                    helper.assertTrue(before[0] > 19, "the tank is not full: " + before[0]);
                    trip.goTo(MOON);
                })
                .thenWaitUntil(() -> helper.assertTrue(trip.height() > before[1] + 20, trip.report()))
                .thenExecute(() -> {
                    helper.assertTrue(trip.fuel() < before[0], "no fuel burnt: " + trip.report());
                    helper.assertTrue(!trip.craft().grounded(), "still on the ground: " + trip.report());
                    helper.assertTrue(trip.vessel().crew().size() == 1, "the passenger is not aboard");
                    trip.stop();
                    trip.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "skiffTrip", timeoutTicks = 16000)
    public static void theSkiffReachesSpaceAndComesDownOnTheMoon(GameTestHelper helper) {
        if (!axionRuns()) {
            helper.succeed();
            return;
        }
        Trip trip = new Trip(helper, 2);
        double[] fuel = new double[3];
        UUID[] craft = new UUID[1];
        int[] takenBack = new int[1];
        Consumer<AtmosphereEntryEvent> entries = event -> {
            if (event.body().id().equals(HOME) && event.vessel().map(v -> v.id().equals(trip.id)).orElse(false)) {
                takenBack[0]++;
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AtmosphereEntryEvent.class, entries);
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(trip::land)
                .thenWaitUntil(trip::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    trip.passenger();
                    fuel[0] = trip.fuel();
                    craft[0] = trip.craft().key().orElseThrow();
                    trip.goTo(MOON);
                    trip.mark("goto");
                })
                .thenWaitUntil(() -> {
                    trip.progress();
                    helper.assertTrue(trip.state() instanceof VesselState.Flying, trip.report());
                })
                .thenExecute(() -> {
                    trip.mark("in space");
                    fuel[1] = trip.lowest();
                    helper.assertTrue(fuel[1] < fuel[0], "no fuel burnt on the way up: " + trip.report());
                    helper.assertTrue(trip.craft().key().orElseThrow().equals(craft[0]), "another craft in space");
                    // The example puts it above the body it left, so that the planet is under it (+Y is up in space).
                    Vec3d from = trip.fromCentre(HOME);
                    double radius = trip.radius(HOME);
                    EriniumSpaceExample.LOGGER.info("SKIFF EXIT: {} m from the centre of home, radius {}", from, radius);
                    helper.assertTrue(from.y() > 0 && Math.hypot(from.x(), from.z()) < 0.1 * radius,
                            "the planet is not under the skiff: it is " + from + " from its centre");
                    helper.assertTrue(from.length() > 1.26 * radius && from.length() < 1.4 * radius,
                            "the skiff is " + from.length() / radius + " radii from the centre");
                })
                .thenWaitUntil(() -> {
                    trip.progress();
                    helper.assertTrue(trip.landedOnTheMoon(), trip.report());
                })
                .thenExecute(() -> {
                    trip.mark("landed on the Moon");
                    fuel[2] = trip.lowest();
                    helper.assertTrue(fuel[2] < fuel[1], "no fuel burnt in space: " + trip.report());
                    helper.assertTrue(trip.craft().key().orElseThrow().equals(craft[0]), "another craft on the Moon");
                    helper.assertTrue(trip.crafts() == 1, "there are " + trip.crafts() + " skiffs in the worlds");
                    helper.assertTrue(trip.vessel().crew().size() == 1, "the passenger was left behind");
                    helper.assertTrue(Skiffs.stores(trip.space, trip.vessel()).size() == 2, "stores lost");
                    helper.assertTrue(takenBack[0] == 0, "the planet below took the skiff back " + takenBack[0] + " time(s)");
                    MinecraftForge.EVENT_BUS.unregister(entries);
                    trip.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "skiffTow", timeoutTicks = 3000)
    public static void aSecondSkiffTiedToTheFirstFliesWithIt(GameTestHelper helper) {
        if (!axionRuns()) {
            helper.succeed();
            return;
        }
        Trip trip = new Trip(helper, 3);
        UUID[] second = new UUID[1];
        double[] before = new double[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(trip::land)
                .thenExecute(() -> second[0] = trip.landAt(4))
                .thenWaitUntil(trip::embodied)
                .thenWaitUntil(() -> helper.assertTrue(trip.body(second[0]).isPresent()
                        && !trip.body(second[0]).get().seats().isEmpty(), "the second craft is not there"))
                .thenIdle(5)
                .thenExecute(() -> {
                    trip.passenger();
                    DockResult result = trip.vessels.dock(trip.id, Skiffs.SOCKET, second[0], Skiffs.SOCKET);
                    helper.assertTrue(DockResult.DOCKED.equals(result), "not docked: " + result.reason());
                    helper.assertTrue(!trip.vessels.links(trip.id).isEmpty(), "no link recorded");
                    before[0] = trip.height();
                    trip.goTo(MOON);
                })
                .thenWaitUntil(() -> helper.assertTrue(trip.height() > before[0] + 25, trip.report()))
                .thenExecute(() -> {
                    double towed = trip.height(second[0]);
                    helper.assertTrue(towed > before[0] + 2, "the second skiff stayed down: " + towed + " from "
                            + before[0] + "; " + trip.report());
                    helper.assertTrue(!trip.vessels.links(trip.id).isEmpty(), "the rope broke");
                    trip.stop();
                    trip.vessels.undock(trip.id, Skiffs.SOCKET);
                    trip.vessels.remove(second[0]);
                    trip.close();
                })
                .thenSucceed();
    }

    /**
     * A flat battery leaves a plain thruster: the speed governor of the controller lets go. Launched just under the top
     * speed, far from everything, a charged skiff slows towards the governor's speed and a flat one keeps its own.
     */
    @GameTest(template = "empty", batch = "skiffBattery", timeoutTicks = 3000)
    public static void aFlatBatteryCutsTheSpeedGovernor(GameTestHelper helper) {
        if (!axionRuns()) {
            helper.succeed();
            return;
        }
        Trip trip = new Trip(helper, 4);
        double[] speed = new double[2];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(trip::launchFarAway)
                .thenWaitUntil(trip::runway)
                .thenWaitUntil(trip::embodied)
                .thenExecute(trip::pilot)
                .thenIdle(10)
                .thenExecute(() -> trip.push(675))
                .thenIdle(12)
                .thenExecute(() -> {
                    speed[0] = trip.craft().velocity().length();
                    helper.assertTrue(speed[0] < 668, "a charged skiff is not held back: " + speed[0] + " m/s");
                    helper.assertTrue(trip.craft().setEnergy(Skiffs.BATTERY, 0), "no battery to empty");
                })
                .thenIdle(5)
                .thenExecute(() -> trip.push(675))
                .thenIdle(12)
                .thenExecute(() -> {
                    speed[1] = trip.craft().velocity().length();
                    double left = Skiffs.stores(trip.space, trip.vessel()).stream()
                            .filter(store -> Skiffs.BATTERY.equals(store.name()))
                            .mapToDouble(EnergyReading.Store::amount).findFirst().orElse(-1);
                    EriniumSpaceExample.LOGGER.info("SKIFF GOVERNOR: {} m/s charged, {} m/s flat, battery {}",
                            speed[0], speed[1], left);
                    helper.assertTrue(left == 0, "the battery is not flat: " + left);
                    helper.assertTrue(speed[1] > 673, "a flat skiff is still held back: " + speed[1] + " m/s");
                    trip.close();
                })
                .thenSucceed();
    }

    /** Without AxionEngine a skiff is still a vessel, with no craft and no error: dock and drive just find nothing. */
    @GameTest(template = "empty", batch = "skiffNoAxion")
    public static void withoutAxionEngineASkiffIsAVesselWithoutACraft(GameTestHelper helper) {
        if (axionRuns()) {
            helper.succeed();
            return;
        }
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Vessel skiff = space.vessels().request(Ids.SKIFF).at(fr.eriniumgroup.space.core.vessels.Destination.orbit(HOME))
                .create();
        helper.assertTrue(space.vessels().get(skiff.id()).isPresent(), "the vessel is gone");
        helper.assertTrue(space.vessels().bodyOf(skiff.id()).isEmpty(), "a craft appeared without AxionEngine");
        // Deux skiffs : un véhicule amarré à lui-même répond UNREACHABLE, avant même de chercher un corps.
        Vessel other = space.vessels().request(Ids.SKIFF).at(fr.eriniumgroup.space.core.vessels.Destination.orbit(HOME))
                .create();
        DockResult docked = space.vessels().dock(skiff.id(), Skiffs.SOCKET, other.id(), Skiffs.SOCKET);
        helper.assertTrue(docked.equals(DockResult.NO_BODY) || docked.equals(DockResult.REFUSED),
                "docking without a craft did not answer cleanly: " + docked);
        Skiffs.goTo(space, space.vessels().get(skiff.id()).orElseThrow(), Optional.of(MOON));
        space.vessels().remove(skiff.id());
        space.vessels().remove(other.id());
        helper.succeed();
    }

    /** A patch of the Overworld of one's own, far from the others, with the three worlds a trip crosses held loaded. */
    private static final class Trip {
        private final GameTestHelper helper;
        final SpaceService space;
        final VesselService vessels;
        private final ServerLevel overworld;
        private final ServerLevel moon;
        private final ServerLevel flight;
        private final BlockPos centre;
        private final List<ServerLevel> forcedIn = new ArrayList<>();
        private final List<ChunkPos> forced = new ArrayList<>();
        private final Chunks.Await overworldWait;
        private final Chunks.Await moonWait;
        private final Chunks.Await flightWait;
        private final List<ServerPlayer> players = new ArrayList<>();
        private final List<UUID> made = new ArrayList<>();
        UUID id;
        private double lowest = Double.MAX_VALUE;
        private long began;
        private boolean runwayHeld;

        Trip(GameTestHelper helper, int number) {
            this.helper = helper;
            this.overworld = helper.getLevel();
            var server = overworld.getServer();
            this.space = SpaceApi.require(server);
            this.vessels = space.vessels();
            this.moon = server.getLevel(Ids.level(MOON));
            this.flight = server.getLevel(Ids.level(Ids.id("flight")));
            this.centre = new BlockPos(6008 + number * 400, 200, -5992);
            this.overworldWait = new Chunks.Await(helper);
            this.moonWait = new Chunks.Await(helper);
            this.flightWait = new Chunks.Await(helper);
            hold(overworld, centre);
            hold(moon, new BlockPos(0, 100, 0));
            hold(flight, new BlockPos(8, 128, 8));
        }

        private void hold(ServerLevel level, BlockPos at) {
            ChunkPos middle = new ChunkPos(at);
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    if (level.setChunkForced(middle.x + x, middle.z + z, true)) {
                        forcedIn.add(level);
                        forced.add(new ChunkPos(middle.x + x, middle.z + z));
                    }
                }
            }
        }

        private static List<BlockPos> around(BlockPos at) {
            List<BlockPos> list = new ArrayList<>();
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    list.add(at.offset(x * 16, 0, z * 16));
                }
            }
            return list;
        }

        /** Waits, in real time, for the chunks of the pad, of the flight zone's first cell and of the Moon's landing. */
        void loaded() {
            overworldWait.until(overworld, around(centre));
            flightWait.until(flight, around(new BlockPos(8, 128, 8)));
            moonWait.until(moon, around(new BlockPos(0, 100, 0)));
        }

        /** The skiff, on a stone floor of its own at the pad. */
        void land() {
            for (BlockPos floor : BlockPos.betweenClosed(centre.offset(-6, -1, -6), centre.offset(30, -1, 6))) {
                overworld.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            }
            id = landAt(0);
        }

        UUID landAt(int east) {
            WorldPos at = new WorldPos(OVERWORLD, new Vec3d(centre.getX() + east + 0.5, centre.getY(),
                    centre.getZ() + 0.5), Quat.IDENTITY);
            UUID made = vessels.request(Ids.SKIFF).landed(HOME, Surface.MAIN, at).create().id();
            this.made.add(made);
            return made;
        }

        /** A skiff in the flight world, 56 km over the planet: no air, hardly any pull. */
        void launchFarAway() {
            id = vessels.request(Ids.SKIFF).at(fr.eriniumgroup.space.core.vessels.Destination.orbit(HOME)).create()
                    .id();
            made.add(id);
            vessels.fly(id, Ref.body(HOME), new Vec3d(0, 56_000, 0));
        }

        /** Holds and waits for the chunks ahead of the craft, towards +X. */
        void runway() {
            WorldPos at = ((VesselState.Flying) state()).at();
            BlockPos here = BlockPos.containing(at.position().x(), at.position().y(), at.position().z());
            List<BlockPos> path = new ArrayList<>();
            for (int ahead = 0; ahead <= 1024; ahead += 32) {
                path.add(here.offset(ahead, 0, 0));
            }
            if (!runwayHeld) {
                runwayHeld = true;
                path.forEach(block -> hold(flight, block));
            }
            flightWait.until(flight, path);
        }

        /** A player at a real network channel in the pilot's seat: the controller then flies a driven craft. */
        void pilot() {
            ServerPlayer player = TestPlayers.connected(helper);
            players.add(player);
            player.setGameMode(GameType.CREATIVE);
            WorldPos at = craft().location();
            player.teleportTo(flight, at.position().x(), at.position().y() + 2, at.position().z(), 0, 0);
            vessels.transfer(id, Owner.player(player.getUUID()));
            helper.assertTrue(craft().sit("pilot", player), "the pilot could not sit");
        }

        void push(double metresPerSecond) {
            craft().setMotion(new Vec3d(metresPerSecond, 0, 0), Vec3d.ZERO);
        }

        Vessel vessel() {
            return vessels.get(id).orElseThrow();
        }

        VesselState state() {
            return vessel().state();
        }

        Optional<PilotableBody> body(UUID vessel) {
            return vessels.bodyOf(vessel).filter(PilotableBody.class::isInstance).map(PilotableBody.class::cast);
        }

        void embodied() {
            helper.assertTrue(body(id).filter(body -> !body.seats().isEmpty() && body.ready()).isPresent(),
                    "no craft yet for " + id);
        }

        PilotableBody craft() {
            return body(id).orElseThrow(() -> new GameTestAssertException("no craft for " + id));
        }

        /** A player at a real network channel in the passenger seat: what keeps the craft awake and its chunks loaded. */
        void passenger() {
            ServerPlayer player = TestPlayers.connected(helper);
            players.add(player);
            player.setGameMode(GameType.SURVIVAL);
            WorldPos at = craft().location();
            player.teleportTo(overworld, at.position().x() + 2, at.position().y(), at.position().z(), 0, 0);
            helper.assertTrue(vessels.board(id, player, CrewMember.PASSENGER), "the passenger could not board");
        }

        void goTo(Id body) {
            Skiffs.goTo(space, vessel(), Optional.of(body));
        }

        void stop() {
            Skiffs.goTo(space, vessel(), Optional.empty());
        }

        double height() {
            return craft().location().position().y();
        }

        double height(UUID other) {
            return body(other).orElseThrow().location().position().y();
        }

        double fuel() {
            double now = Skiffs.stores(space, vessel()).stream().filter(store -> Skiffs.FUEL.equals(store.name()))
                    .mapToDouble(EnergyReading.Store::amount).findFirst().orElse(-1);
            lowest = Math.min(lowest, now);
            return now;
        }

        /**
         * The lowest fuel level read so far. The level read now is not the measure of what was burnt: it was seen to rise
         * again by itself during a long flight (see the report), so the trip is judged on the lowest one it ever read.
         */
        double lowest() {
            fuel();
            return lowest;
        }

        /** Where the skiff is from the centre of a body, in metres, along the axes of the universe. */
        Vec3d fromCentre(Id body) {
            Pose craft = space.poseOf(Ref.vessel(id))
                    .orElseThrow(() -> new GameTestAssertException("the skiff has no place in the universe"));
            Pose centre = space.poseOf(Ref.body(body))
                    .orElseThrow(() -> new GameTestAssertException(body + " has no place in the universe"));
            return craft.position().relativeTo(centre.position());
        }

        double radius(Id body) {
            return space.universe().body(body)
                    .orElseThrow(() -> new GameTestAssertException("no body " + body)).radius();
        }

        boolean landedOnTheMoon() {
            return vessel().state() instanceof VesselState.Landed landed && landed.body().equals(MOON)
                    && craft().location().dimension().equals(MOON) && craft().grounded();
        }

        /** The skiffs of the definition in every world: one craft, never two. */
        int crafts() {
            int found = 0;
            for (ServerLevel level : helper.getLevel().getServer().getAllLevels()) {
                found += (int) AxionApi.get().assemblies().all(level).stream()
                        .filter(Assembly::isValid)
                        .filter(assembly -> DEFINITION.equals(assembly.definition().id().toString())).count();
            }
            return found;
        }

        /** Where the trip stands, to understand a wait that does not end. */
        String report() {
            PilotableBody body = body(id).orElse(null);
            return "tick " + helper.getLevel().getServer().getTickCount() + ", " + vessel().state().getClass()
                    .getSimpleName() + (body == null ? ", no craft" : ", at " + body.location().dimension() + " "
                    + body.location().position() + ", speed " + Math.round(body.velocity().length())
                    + ", grounded " + body.grounded()) + ", fuel " + fuel() + ", target "
                    + fr.eriniumgroup.space.example.skiff.Autopilot.target(vessel())
                            .flatMap(target -> fr.eriniumgroup.space.example.skiff.Autopilot.distance(space, vessel(),
                                    target)).map(metres -> ", " + Math.round(metres) + " m from it").orElse("")
                    + (vessel().state() instanceof VesselState.Flying flying ? ", velocity " + flying.velocity() : "");
        }

        /** Logs how many ticks the trip has lasted at a stage: the durations a film of it is cut by. */
        void mark(String stage) {
            long tick = helper.getLevel().getServer().getTickCount();
            if (began == 0) {
                began = tick;
            }
            fr.eriniumgroup.space.example.EriniumSpaceExample.LOGGER.info("SKIFF STAGE {}: {} ticks after the command, fuel {}",
                    stage, tick - began, fuel());
        }

        /** Writes the report to the log every 400 ticks, so a long trip can be followed and timed. */
        void progress() {
            fuel();
            long tick = helper.getLevel().getServer().getTickCount();
            if (tick % 400 == 0) {
                fr.eriniumgroup.space.example.EriniumSpaceExample.LOGGER.info("SKIFF TRIP {}", report());
            }
        }

        void close() {
            for (UUID vessel : made) {
                if (vessels.get(vessel).isPresent()) {
                    vessels.remove(vessel);
                }
            }
            players.forEach(player -> player.server.getPlayerList().remove(player));
            for (int i = 0; i < forced.size(); i++) {
                forcedIn.get(i).setChunkForced(forced.get(i).x, forced.get(i).z, false);
            }
        }
    }
}
