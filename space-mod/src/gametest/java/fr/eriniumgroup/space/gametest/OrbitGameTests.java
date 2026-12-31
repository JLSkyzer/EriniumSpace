package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.config.TrajectoryLoading;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Un engin sans propulsion, dans le vide, tourne autour de Terra : ses tours sont suivis au journal (lignes
 * {@code orbit …}). {@code orbitProbe} est une mesure longue, jouée seulement avec {@code -Pmeasure=<sample>[,<lead>]} :
 * les ticks entre deux lectures de la pesanteur radiale (0 : le réglage d'origine), puis l'avance de visée en ticks ; avec
 * une avance donnée, seules les deux premières orbites, deux tours chacune ; avec une troisième valeur, les cinq, chacune
 * pour cette part de ses tours (de quoi avoir des retenues de chunks sans emplir la mémoire) ; une quatrième, le nom d'un
 * {@link TrajectoryLoading}, dit pour qui le moteur fait charger la course.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class OrbitGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    /** La pesanteur de Terra au sol, fois le carré de son rayon. */
    private static final double MU = 9.81 * 10_000.0 * 10_000.0;

    private OrbitGameTests() {
    }

    /** Une orbite à suivre : son rayon de départ, le rayon opposé, dans le plan horizontal ou debout. */
    private static final class Orbit {
        final String name;
        final double start;
        final double opposite;
        final double angle;
        final boolean upright;
        final double revolutions;
        UUID id;
        ServerPlayer pilot;
        double turned;
        double lastAngle;
        double firstAxis;
        double lastAxis;
        double low = Double.MAX_VALUE;
        double high;
        double speed;
        double launched;
        int held;
        int ticks;
        int still;
        int stillRun;
        int longestStill;
        int unticked;
        int jumps;
        int drops;
        int rounds;
        Vec3d block;
        boolean done;
        /** Le plus grand écart relatif du demi-grand axe et des apsides, tour par tour. */
        double axisError;

        Orbit(String name, double start, double opposite, double angle, boolean upright, double revolutions) {
            this.name = name;
            this.start = start;
            this.opposite = opposite;
            this.angle = angle;
            this.upright = upright;
            this.revolutions = revolutions;
        }

        Vec3d place() {
            double x = start * Math.cos(angle);
            double other = start * Math.sin(angle);
            return upright ? new Vec3d(x, other, 0) : new Vec3d(x, 0, other);
        }

        /** La direction du mouvement en un point de l'orbite, à angle droit du rayon. */
        Vec3d along(Vec3d at) {
            Vec3d side = upright ? new Vec3d(-at.y(), at.x(), 0) : new Vec3d(-at.z(), 0, at.x());
            return side.scale(1 / side.length());
        }

        double angleOf(Vec3d at) {
            return Math.atan2(upright ? at.y() : at.z(), at.x());
        }
    }

    /**
     * Une orbite ronde et une allongée, un tour chacune : le demi-grand axe reste le sien à un millième près, les apsides à
     * deux millièmes.
     */
    @GameTest(template = "empty", batch = "orbitHolds", timeoutTicks = 40_000)
    public static void anOrbitWithoutThrustKeepsItsShape(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        follow(helper, List.of(new Orbit("round", 13_000, 13_000, 0, false, 1),
                new Orbit("long", 17_000, 21_000, Math.PI, true, 1)), 0.001);
    }

    @GameTest(template = "empty", batch = "orbitProbe", timeoutTicks = 400_000)
    public static void orbitProbe(GameTestHelper helper) {
        String measure = System.getProperty("eriniumspace.measure");
        if (measure == null || AxionBodyGameTests.skipped(helper)) {
            helper.succeed();
            return;
        }
        String[] asked = measure.trim().split(",");
        int sample = Integer.parseInt(asked[0]);
        double part = asked.length > 2 ? Double.parseDouble(asked[2]) : 1;
        List<Orbit> orbits = asked.length == 2
                ? List.of(new Orbit("A round 13 km", 13_000, 13_000, 0, false, 2),
                        new Orbit("B round upright 19 km", 19_000, 19_000, Math.PI / 2, true, 2))
                : List.of(new Orbit("A round 13 km", 13_000, 13_000, 0, false, 6 * part),
                new Orbit("B round upright 19 km", 19_000, 19_000, Math.PI / 2, true, 3 * part),
                new Orbit("C round 25 km", 25_000, 25_000, Math.PI, false, 3 * part),
                new Orbit("D long 28-46 km", 28_000, 46_000, -Math.PI / 2, false, 2 * part),
                new Orbit("E round 56 km", 56_000, 56_000, Math.PI / 4, false, 1.2 * part));
        follow(helper, orbits, Double.NaN, sample, asked.length > 1 ? Double.parseDouble(asked[1]) : Double.NaN,
                asked.length > 3 ? TrajectoryLoading.valueOf(asked[3]) : null);
    }

    private static void follow(GameTestHelper helper, List<Orbit> orbits, double tolerance) {
        follow(helper, orbits, tolerance, 0, Double.NaN, null);
    }

    private static void follow(GameTestHelper helper, List<Orbit> orbits, double tolerance, int sample, double lead,
            @Nullable TrajectoryLoading loading) {
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Body home = space.universe().body(HOME).orElseThrow();
        // Terra déclare sa pesanteur et aucun air : rien ne doit freiner.
        space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(), BodyEnvironment.builder().build()).build());
        // Des pilotes simulés autour de qui le serveur charge le moins possible : une zone haute de 2416 blocs, parcourue
        // pendant des dizaines de milliers de ticks, emplit sinon la mémoire.
        var players = helper.getLevel().getServer().getPlayerList();
        int view = players.getViewDistance();
        players.setViewDistance(2);
        // Après le ciel, qui remet les réglages à leur valeur d'origine.
        if (sample > 0) {
            Settings.hold(SpaceConfig.AXION_RADIAL_SAMPLE_TICKS, sample);
        }
        if (!Double.isNaN(lead)) {
            Settings.hold(SpaceConfig.AXION_RADIAL_LEAD_TICKS, lead);
        }
        if (loading != null) {
            Settings.hold(SpaceConfig.TRAJECTORY_LOADING, loading);
        }
        Id held = new Id(EriniumSpace.ID, "test_orbit");
        orbits.forEach(orbit -> orbit.id = sky.craft(TestDeclarations.TWO_SEATS));
        helper.startSequence()
                .thenExecute(() -> orbits.forEach(orbit -> sky.fly(orbit.id, orbit.place())))
                .thenWaitUntil(() -> {
                    helper.assertTrue(Settings.settled(), "settings");
                    orbits.forEach(orbit -> sky.ready(orbit.id));
                })
                .thenExecute(() -> orbits.forEach(orbit -> {
                    orbit.pilot = sky.pilot(orbit.id, GameType.CREATIVE);
                    sky.body(orbit.id).hold(held);
                }))
                .thenIdle(20)
                .thenExecute(() -> orbits.forEach(orbit -> launch(sky, orbit, held)))
                .thenWaitUntil(() -> {
                    orbits.stream().filter(orbit -> !orbit.done).forEach(orbit -> sample(helper, sky, orbit));
                    long left = orbits.stream().filter(orbit -> !orbit.done).count();
                    if (left > 0) {
                        throw new GameTestAssertException(left + " orbits still turning");
                    }
                })
                .thenExecute(() -> {
                    space.bodies().reset(HOME);
                    Settings.reset();
                    players.setViewDistance(view);
                    sky.close();
                    if (!Double.isNaN(tolerance)) {
                        for (Orbit orbit : orbits) {
                            helper.assertTrue(orbit.axisError < tolerance, "orbit " + orbit.name + " drifted by "
                                    + orbit.axisError + " of its size (" + tolerance + " allowed)");
                        }
                    }
                })
                .thenSucceed();
    }

    private static void launch(FlightGameTests.Sky sky, Orbit orbit, Id held) {
        Vec3d at = sky.space(orbit.id);
        double radius = at.length();
        double speed = Math.sqrt(MU * 2 * orbit.opposite / (radius * (radius + orbit.opposite)));
        sky.body(orbit.id).unhold(held);
        sky.body(orbit.id).setMotion(orbit.along(at).scale(speed), Vec3d.ZERO);
        orbit.speed = speed;
        orbit.launched = speed;
        orbit.lastAngle = orbit.angleOf(at);
        orbit.firstAxis = axis(radius, speed);
        orbit.lastAxis = orbit.firstAxis;
        orbit.block = sky.at(orbit.id);
        EriniumSpace.LOGGER.info(String.format(Locale.ROOT, "orbit %s: launched at %.1f m, %.2f m/s, semi-major axis "
                + "%.1f m", orbit.name, radius, speed, orbit.firstAxis));
    }

    private static double axis(double radius, double speed) {
        return 1 / (2 / radius - speed * speed / MU);
    }

    private static void sample(GameTestHelper helper, FlightGameTests.Sky sky, Orbit orbit) {
        sky.state(orbit.id);
        Vec3d at = sky.space(orbit.id);
        Vec3d velocity = sky.body(orbit.id).velocity();
        Vec3d block = sky.at(orbit.id);
        double radius = at.length();
        double speed = velocity.length();
        double moved = block.minus(orbit.block).length();
        // Comme le paquet de regard d'un client : le monde suit la place du passager.
        sky.level.getChunkSource().move(orbit.pilot);
        orbit.ticks++;
        if (speed < orbit.launched * 0.05) {
            // Tenu devant un chunk pas prêt : ce serveur enchaîne ses ticks et ne charge alors presque plus rien. Une
            // tenue dure le temps réel d'un serveur à vingt ticks par seconde, sans quoi elle compte des milliers de ticks.
            Chunks.pace(sky.level);
            orbit.held++;
        }
        orbit.stillRun = moved < 1e-9 ? orbit.stillRun + 1 : 0;
        orbit.longestStill = Math.max(orbit.longestStill, orbit.stillRun);
        if (orbit.ticks % 500 == 0) {
            EriniumSpace.LOGGER.info(String.format(Locale.ROOT, "orbit %s: tick %d, %.3f turns, r %.1f m, %.2f m/s "
                    + "(%.2f outward), %d held ticks, %d still ticks (longest run %d), %d chunks, %d MB", orbit.name,
                    orbit.ticks, orbit.turned / (2 * Math.PI), radius, speed,
                    (at.x() * velocity.x() + at.y() * velocity.y() + at.z() * velocity.z()) / radius, orbit.held,
                    orbit.still, orbit.longestStill, sky.level.getChunkSource().getLoadedChunksCount(),
                    (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20));
        }
        if (moved < 1e-9) {
            orbit.still++;
        } else if (moved > 3 * speed * 0.05 / sky.body(orbit.id).distanceFactor() + 8) {
            orbit.jumps++;
        }
        if (Math.abs(speed - orbit.speed) > 1) {
            orbit.drops++;
        }
        if (moved >= 1e-9 && !sky.level.isPositionEntityTicking(BlockPos.containing(block.x(), block.y(), block.z()))) {
            orbit.unticked++;
        }
        orbit.block = block;
        orbit.speed = speed;
        orbit.low = Math.min(orbit.low, radius);
        orbit.high = Math.max(orbit.high, radius);
        double angle = orbit.angleOf(at);
        double turn = Math.IEEEremainder(angle - orbit.lastAngle, 2 * Math.PI);
        orbit.turned += turn;
        orbit.lastAngle = angle;
        double done = orbit.turned / (2 * Math.PI);
        boolean last = done >= orbit.revolutions;
        if (done >= orbit.rounds + 1 || last) {
            double axis = axis(radius, speed);
            // Excentricité : le vecteur de Laplace.
            double dot = at.x() * velocity.x() + at.y() * velocity.y() + at.z() * velocity.z();
            double eccentricity = at.scale((speed * speed - MU / radius) / MU).minus(velocity.scale(dot / MU)).length();
            double low = Math.min(orbit.start, orbit.opposite);
            double high = Math.max(orbit.start, orbit.opposite);
            // Les apsides se lisent sur la place d'un tick : deux fois la tolérance du demi-grand axe.
            double error = Math.max(Math.abs(axis - orbit.firstAxis) / orbit.firstAxis,
                    Math.max(Math.abs(orbit.low - low) / low, Math.abs(orbit.high - high) / high) / 2);
            orbit.axisError = Math.max(orbit.axisError, error);
            EriniumSpace.LOGGER.info(String.format(Locale.ROOT, "orbit %s rev %.2f: %d ticks, r %.1f..%.1f m, "
                            + "semi-major axis %.1f m (%+.1f since last, %+.1f since launch), eccentricity %.6f, "
                            + "%d held ticks, %d still ticks, %d jumps, %d speed steps over 1 m/s, %d moves in chunks not ticking",
                    orbit.name, done, orbit.ticks,
                    orbit.low, orbit.high, axis, axis - orbit.lastAxis, axis - orbit.firstAxis, eccentricity,
                    orbit.held, orbit.still, orbit.jumps, orbit.drops, orbit.unticked));
            orbit.lastAxis = axis;
            orbit.low = Double.MAX_VALUE;
            orbit.high = 0;
            orbit.rounds++;
            orbit.done = last;
        }
    }

    /** Sans pesanteur ni air, un engin lancé garde sa vitesse, sauf l'amortissement que sa definition déclare. */
    @GameTest(template = "empty", batch = "dampingProbe", timeoutTicks = 2000)
    public static void dampingProbe(GameTestHelper helper) {
        if (System.getProperty("eriniumspace.measure") == null || AxionBodyGameTests.skipped(helper)) {
            helper.succeed();
            return;
        }
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        Settings.hold(SpaceConfig.AXION_RADIAL_GRAVITY, false);
        List<Id> types = List.of(TestDeclarations.TWO_SEATS, TestDeclarations.SLED, TestDeclarations.CRAFT);
        List<UUID> ids = new ArrayList<>();
        types.forEach(type -> ids.add(sky.craft(type)));
        helper.startSequence()
                .thenExecute(() -> {
                    for (int i = 0; i < ids.size(); i++) {
                        sky.fly(ids.get(i), new Vec3d(i * 3000.0, 30_000, 0));
                    }
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(Settings.settled(), "settings");
                    ids.forEach(sky::ready);
                })
                // La luge et le buggy n'ont pas le siège du skiff d'essai : leur premier siège.
                .thenExecute(() -> ids.forEach(id -> {
                    ServerPlayer pilot = sky.near(id, GameType.CREATIVE, 2);
                    SpaceApi.require(helper.getLevel().getServer()).vessels().transfer(id, Owner.player(pilot.getUUID()));
                    helper.assertTrue(sky.body(id).sit(sky.body(id).seats().get(0).name(), pilot), "not seated");
                }))
                .thenIdle(20)
                .thenExecute(() -> ids.forEach(id -> sky.body(id).setMotion(new Vec3d(45, 0, 0), Vec3d.ZERO)))
                .thenIdle(200)
                .thenExecute(() -> {
                    for (int i = 0; i < ids.size(); i++) {
                        EriniumSpace.LOGGER.info(String.format(Locale.ROOT, "orbit damping %s: 45 m/s became %.3f m/s "
                                + "after 200 ticks of vacuum without gravity", types.get(i),
                                sky.body(ids.get(i)).velocity().length()));
                    }
                    Settings.reset();
                    sky.close();
                })
                .thenSucceed();
    }
}
