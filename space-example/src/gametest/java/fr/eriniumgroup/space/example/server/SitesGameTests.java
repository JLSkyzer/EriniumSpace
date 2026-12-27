package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.ExampleConfig;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.SiteKey;
import fr.eriniumgroup.space.example.content.ExampleContent;
import fr.eriniumgroup.space.example.gametest.Cfg;
import fr.eriniumgroup.space.example.gametest.Chunks;
import fr.eriniumgroup.space.example.gametest.StartLog;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Ce que {@code Sites} fait d'un lieu qu'il bâtit par le service de constructions du moteur, dans tous ses états : la reprise
 * d'une pose que l'arrêt du serveur a coupée, le refus définitif, le refus qui passe, l'abandon à l'échéance, la pose qui
 * échoue, un rappel qui lève, les restes d'un arrêt brutal. Dans le paquet de {@code Sites} (qui n'expose rien d'interne) : ce
 * qu'on y prouve ne passe pas par une navette.
 *
 * <p>Chaque essai prend un astéroïde jamais visité à partir d'un rang qui lui est propre (le monde d'essai survit d'un essai à
 * l'autre, et les essais d'un lot tournent ensemble), et retire sa région à la fin.
 */
@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class SitesGameTests {
    private SitesGameTests() {
    }

    // Aides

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

    /** Une attente de temps réel : tant que la condition est fausse, le tick laisse 50 ms au serveur et échoue. */
    private static void until(GameTestHelper helper, boolean condition, String what) {
        if (!condition) {
            Chunks.pace(helper.getLevel().getServer());
            throw new GameTestAssertException(what);
        }
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(server(helper));
    }

    /** Un astéroïde que personne n'a visité, à partir du rang {@code from} : la clé qu'une destination porte. */
    private static String fresh(SpaceService space, int from) {
        Body sun = space.universe().body(Ids.id("sun")).orElseThrow();
        AsteroidField belt = AsteroidField.of(sun).orElseThrow();
        for (int index = from; index < belt.count(); index++) {
            String name = SiteKey.asteroid(sun.id(), index);
            boolean visited = space.regions().all().stream()
                    .anyMatch(r -> r.type().equals(Ids.SITE) && r.data().getString("Place").startsWith(name + "|"));
            if (!visited) {
                return new SiteKey(name, sun.id(), belt.asteroid(sun.id(), index).orbit()).write();
            }
        }
        throw new GameTestAssertException("every asteroid from " + from + " was visited");
    }

    private static String nameOf(String text) {
        return SiteKey.read(text).orElseThrow().name();
    }

    private static Sites.Opened open(MinecraftServer server, String text) {
        return Sites.open(server, text).orElseThrow(() -> new GameTestAssertException("the place was not opened"));
    }

    private static boolean planned(SpaceService space, UUID region) {
        return space.structures().blueprint(Ids.id("site/" + region)).isPresent();
    }

    private static boolean pending(SpaceService space, UUID region) {
        return space.regions().get(region).map(r -> r.data().getBoolean("Pending")).orElse(false);
    }

    private static void setPending(SpaceService space, UUID region) {
        Region current = space.regions().get(region).orElseThrow();
        CompoundTag data = current.data();
        data.putBoolean("Pending", true);
        space.regions().setData(region, data);
    }

    /** Ce que le lieu de ce nom a laissé : sa région, son plan, les prises de chunks qui portent son nom. */
    private static String leftBy(MinecraftServer server, SpaceService space, String name) {
        List<String> left = new ArrayList<>();
        Sites.visited(server, name).ifPresent(region -> {
            left.add("region " + region.id());
            if (planned(space, region.id())) {
                left.add("plan site/" + region.id());
            }
            space.chunks().heldBy(region.id()).forEach(hold -> left.add("hold " + hold.reason()));
        });
        return String.join(", ", left);
    }

    /**
     * Les plans de lieux et les prises « building » qui existent, quels qu'ils soient : pour un essai qui a son lot à lui (un lieu
     * refusé n'a plus de région où les chercher).
     */
    private static String strays(SpaceService space) {
        List<String> left = new ArrayList<>();
        space.structures().blueprints().stream().filter(info -> info.id().path().startsWith("site/"))
                .forEach(info -> left.add("plan " + info.id()));
        space.chunks().all().stream().filter(hold -> hold.reason().startsWith("building " + EriniumSpaceExample.ID + ":site/"))
                .forEach(hold -> left.add("hold " + hold.reason()));
        return String.join(", ", left);
    }

    private static void dropPlan(SpaceService space, Id plan) {
        try {
            if (space.structures().blueprint(plan).isPresent()) {
                space.structures().delete(plan);
            }
        } catch (RuntimeException e) {
            EriniumSpaceExample.LOGGER.warn("[sites test] could not delete {}: {}", plan, e.toString());
        }
    }

    /** Retire le lieu de ce nom et ce qui l'accompagne, sans rien juger : un essai tombé ne laisse rien au suivant. */
    private static void clean(MinecraftServer server, SpaceService space, String name) {
        try {
            Sites.visited(server, name).ifPresent(region -> {
                space.regions().remove(region.id());
                Id plan = Ids.id("site/" + region.id());
                if (space.structures().blueprint(plan).isPresent()) {
                    space.structures().delete(plan);
                }
            });
        } catch (RuntimeException e) {
            EriniumSpaceExample.LOGGER.warn("[sites test] could not clean {}: {}", name, e.toString());
        }
    }

    private static void air(ServerLevel level, Box zone) {
        for (int y = zone.minY(); y <= zone.maxY(); y++) {
            for (int z = zone.minZ(); z <= zone.maxZ(); z++) {
                for (int x = zone.minX(); x <= zone.maxX(); x++) {
                    BlockPos at = new BlockPos(x, y, z);
                    if (!level.getBlockState(at).isAir()) {
                        level.removeBlockEntity(at);
                        level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
                    }
                }
            }
        }
    }

    private static Blueprint tiny() {
        return Blueprint.builder(2, 2, 2).block(0, 0, 0, "minecraft:stone").build();
    }

    // La reprise après un arrêt

    /**
     * Un arrêt du serveur en pleine pose : le moteur défait ce qui était écrit, le drapeau {@code Pending} reste, et la visite
     * suivante bâtit le lieu de nouveau, par une nouvelle pose, sans le refaire deux fois ni en laisser de reste.
     */
    @GameTest(template = "empty", batch = "sitesPlain", timeoutTicks = 3000)
    public static void aBuildStoppedInTheMiddleIsRedoneAtTheNextVisit(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService space = space(helper);
        String text = fresh(space, 100);
        String name = nameOf(text);
        StartLog log = new StartLog();
        Sites.Opened[] site = new Sites.Opened[2];
        Boolean[] told = new Boolean[2];
        Box[] zone = new Box[1];
        String[] problem = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    site[0] = open(server, text);
                    Sites.whenReady(site[0], built -> told[0] = built);
                    check(Sites.building(site[0]), "the first visit builds nothing");
                    check(pending(space, site[0].region().id()), "a place being built is not marked as pending");
                }))
                .thenWaitUntil(guard(() -> until(helper, told[0] != null, "the first build is not over")))
                .thenExecute(guard(() -> {
                    check(told[0], "the first build failed");
                    check(!pending(space, site[0].region().id()), "the place is still pending once built");
                    check(leftBy(server, space, name).equals("region " + site[0].region().id()),
                            "a built place leaves more than its region: " + leftBy(server, space, name));
                    check(log.placing(Ids.SPACE, site[0].pad()).size() == 1, "the first visit started "
                            + log.placing(Ids.SPACE, site[0].pad()).size() + " jobs");
                    zone[0] = log.placing(Ids.SPACE, site[0].pad()).get(0).box();
                    // L'arrêt : le moteur défait la pose (la zone est vide), le drapeau reste, la mémoire de Sites est perdue.
                    air(Game.spaceLevel(server), zone[0]);
                    setPending(space, site[0].region().id());
                    site[1] = open(server, text);
                    Sites.whenReady(site[1], built -> told[1] = built);
                    check(Sites.building(site[1]), "a pending place was not built again");
                    check(site[1].region().id().equals(site[0].region().id()), "the place got a second region");
                    check(site[1].pad().equals(site[0].pad()), "the pad moved");
                }))
                .thenWaitUntil(guard(() -> until(helper, told[1] != null, "the second build is not over")))
                .thenExecute(guard(() -> {
                    try {
                        check(told[1], "the second build failed");
                        ServerLevel level = Game.spaceLevel(server);
                        check(log.placing(Ids.SPACE, site[0].pad()).size() == 2, "the visits started "
                                + log.placing(Ids.SPACE, site[0].pad()).size() + " jobs, not 2");
                        check(level.getBlockState(site[0].pad()).is(ExampleContent.LAUNCH_PAD.get()),
                                "no pad after the second build: " + level.getBlockState(site[0].pad()));
                        check(!level.getBlockState(site[0].pad().below(5)).isAir(), "no rock under the pad");
                        check(!pending(space, site[0].region().id()), "the place is still pending once built again");
                        check(leftBy(server, space, name).equals("region " + site[0].region().id()),
                                "the second build left more than the region: " + leftBy(server, space, name));
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    log.close();
                    clean(server, space, name);
                }))
                .thenExecute(guard(() -> check(problem[0] == null, problem[0])))
                .thenSucceed();
    }

    // Un refus définitif

    /**
     * Le moteur refuse de planifier le lieu pour de bon ({@code structures.maxVolume} trop bas) : à la première visite comme à
     * la reprise d'une pose coupée, il n'y a plus de lieu. Jamais un pas de tir posé dans le vide, ni région, ni plan, ni prise
     * laissés.
     */
    @GameTest(template = "empty", batch = "sitesRefused", timeoutTicks = 3000)
    public static void aPlaceTheEngineWillNotPlanIsNotOpenedAndLeavesNothing(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService space = space(helper);
        String known = fresh(space, 150);
        String unknown = fresh(space, 160);
        StartLog log = new StartLog();
        Sites.Opened[] site = new Sites.Opened[1];
        Boolean[] told = new Boolean[1];
        String[] problem = new String[1];
        var volume = Cfg.engine("structures.maxVolume");
        helper.startSequence()
                .thenExecute(guard(() -> {
                    site[0] = open(server, known);
                    Sites.whenReady(site[0], built -> told[0] = built);
                }))
                .thenWaitUntil(guard(() -> until(helper, told[0] != null, "the first build is not over")))
                .thenExecute(guard(() -> {
                    check(told[0], "the first build failed");
                    // Une pose coupée par un arrêt : le drapeau reste, et le moteur refuse maintenant le plan.
                    setPending(space, site[0].region().id());
                    Cfg.hold(volume, 100);
                }))
                .thenWaitUntil(guard(() -> check(Cfg.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    try {
                        check(Sites.open(server, known).isEmpty(), "a place the engine would not plan was opened again");
                        check(leftBy(server, space, nameOf(known)).isEmpty() && strays(space).isEmpty(),
                                "a refused resume left: " + leftBy(server, space, nameOf(known)) + " " + strays(space));
                        check(Sites.open(server, unknown).isEmpty(), "a place the engine would not plan was opened");
                        check(leftBy(server, space, nameOf(unknown)).isEmpty() && strays(space).isEmpty(),
                                "a refused visit left: " + leftBy(server, space, nameOf(unknown)) + " " + strays(space));
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    Cfg.release(volume);
                }))
                .thenWaitUntil(guard(() -> check(Cfg.settled(), "the settings are not back yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    log.close();
                    clean(server, space, nameOf(known));
                    clean(server, space, nameOf(unknown));
                    check(problem[0] == null, problem[0]);
                }))
                .thenSucceed();
    }

    // Un refus qui passe

    /**
     * Un plafond de chunks tenus atteint ({@code chunks.maxTotal}) est un refus qui passe : le lieu attend que la place se libère
     * et se bâtit ensuite ; il ne sort pas de {@code open} en exception, et ne laisse pas une région sans pose.
     */
    @GameTest(template = "empty", batch = "sitesHoldLimit", timeoutTicks = 3000)
    public static void aLimitOfHeldChunksIsWaitedForNotFatal(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService space = space(helper);
        String text = fresh(space, 200);
        String name = nameOf(text);
        StartLog log = new StartLog();
        Sites.Opened[] site = new Sites.Opened[1];
        Boolean[] told = new Boolean[1];
        String[] problem = new String[1];
        var total = Cfg.engine("chunks.maxTotal");
        helper.startSequence()
                .thenExecute(guard(() -> Cfg.hold(total, 1)))
                .thenWaitUntil(guard(() -> check(Cfg.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    try {
                        site[0] = open(server, text);
                        Sites.whenReady(site[0], built -> told[0] = built);
                        check(Sites.building(site[0]), "the visit does not wait for the engine");
                    } catch (GameTestAssertException | SpaceRefusedException e) {
                        problem[0] = "the visit failed on a limit that passes: " + e;
                    }
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    if (problem[0] == null) {
                        check(told[0] == null, "the visitors were told " + told[0] + " while the engine refused the chunks");
                        check(Sites.visited(server, name).isPresent(), "the place was forgotten on a limit that passes");
                        check(log.placing(Ids.SPACE, site[0].pad()).isEmpty(), "a job started without its chunks");
                    }
                    Cfg.release(total);
                }))
                .thenWaitUntil(guard(() -> check(Cfg.settled(), "the settings are not back yet")))
                .thenIdle(2)
                .thenWaitUntil(guard(() -> until(helper, problem[0] != null || told[0] != null,
                        "the place was not built once the limit was lifted")))
                .thenExecute(guard(() -> {
                    try {
                        check(problem[0] == null, problem[0]);
                        check(told[0], "the build failed once the limit was lifted");
                        check(log.placing(Ids.SPACE, site[0].pad()).size() == 1, "the place started "
                                + log.placing(Ids.SPACE, site[0].pad()).size() + " jobs");
                        check(leftBy(server, space, name).equals("region " + site[0].region().id()),
                                "the build left more than the region: " + leftBy(server, space, name));
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    log.close();
                    clean(server, space, name);
                }))
                .thenExecute(guard(() -> check(problem[0] == null, problem[0])))
                .thenSucceed();
    }

    /** Ce qu'il faut pour qu'un autre travail tienne la zone d'un lieu déjà bâti : le plan qui la tient, sa prise, le travail. */
    private static final class Blocker {
        UUID hold;
        Id plan;
        StructureJob<?> job;
    }

    /**
     * Prépare un lieu bâti puis « interrompu » (zone vidée, drapeau {@code Pending}) dont un autre travail, lent, tient la zone :
     * la visite suivante ne peut pas poser tant que ce travail dure.
     */
    private static Box interrupted(MinecraftServer server, SpaceService space, StartLog log, Sites.Opened site) {
        Box zone = log.placing(Ids.SPACE, site.pad()).get(0).box();
        air(Game.spaceLevel(server), zone);
        setPending(space, site.region().id());
        return zone;
    }

    /** Les chunks de la zone restent chargés pour l'essai (le lieu bâti les a rendus, et rien d'autre ne les tient). */
    private static void keepLoaded(SpaceService space, Blocker blocker, Box zone) {
        blocker.hold = space.chunks().request(Ids.SPACE).box(zone).owner(UUID.randomUUID()).reason("sites test").hold().id();
    }

    private static void block(SpaceService space, Blocker blocker, Box zone, BlockPos pad) {
        blocker.plan = Ids.id("test/block_" + UUID.randomUUID().toString().substring(0, 8));
        space.structures().register(blocker.plan, tiny());
        blocker.job = space.structures().place(blocker.plan).at(Ids.SPACE, pad).pace(1).submit();
    }

    private static void unblock(SpaceService space, Blocker blocker) {
        try {
            if (blocker.job != null) {
                blocker.job.cancel();
            }
            if (blocker.hold != null) {
                space.chunks().release(blocker.hold);
            }
        } catch (RuntimeException e) {
            EriniumSpaceExample.LOGGER.warn("[sites test] could not lift the blocker: {}", e.toString());
        }
    }

    /**
     * Une zone que tient un autre travail ({@code OVERLAP}) est un refus qui passe : le lieu attend, ne perd pas sa région ni
     * son plan, et se bâtit dès que l'autre travail rend la zone (un travail de reprise ou un autre mod peuvent la tenir un
     * moment).
     */
    @GameTest(template = "empty", batch = "sitesPlain", timeoutTicks = 3000)
    public static void aZoneAnotherJobHoldsIsWaitedFor(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService space = space(helper);
        String text = fresh(space, 250);
        String name = nameOf(text);
        StartLog log = new StartLog();
        Sites.Opened[] site = new Sites.Opened[2];
        Boolean[] told = new Boolean[2];
        Box[] zone = new Box[1];
        Blocker blocker = new Blocker();
        String[] problem = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    site[0] = open(server, text);
                    Sites.whenReady(site[0], built -> told[0] = built);
                }))
                .thenWaitUntil(guard(() -> until(helper, told[0] != null, "the first build is not over")))
                .thenExecute(guard(() -> {
                    check(told[0], "the first build failed");
                    zone[0] = interrupted(server, space, log, site[0]);
                    keepLoaded(space, blocker, zone[0]);
                }))
                .thenWaitUntil(guard(() -> until(helper, Chunks.ready(Game.spaceLevel(server), site[0].pad()),
                        "the chunks of the zone are not loaded yet")))
                .thenExecute(guard(() -> {
                    block(space, blocker, zone[0], site[0].pad());
                    site[1] = open(server, text);
                    Sites.whenReady(site[1], built -> told[1] = built);
                    check(Sites.building(site[1]), "the pending place is not being built");
                }))
                .thenIdle(20)
                .thenExecute(guard(() -> {
                    try {
                        check(told[1] == null, "the visitors were told " + told[1] + " while another job held the zone");
                        check(Sites.visited(server, name).isPresent(), "the place was forgotten on a refusal that passes");
                        check(planned(space, site[0].region().id()), "the plan was deleted while the place waits");
                        check(log.placing(Ids.SPACE, site[0].pad(), blocker.job.id()).size() == 1,
                                "the place started a job over the zone another job held");
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    blocker.job.cancel();
                }))
                .thenWaitUntil(guard(() -> until(helper, told[1] != null, "the place was not built once the zone was free")))
                .thenExecute(guard(() -> {
                    try {
                        check(told[1], "the build failed once the zone was free");
                        check(log.placing(Ids.SPACE, site[0].pad(), blocker.job.id()).size() == 2,
                                "the visits started " + log.placing(Ids.SPACE, site[0].pad(), blocker.job.id()).size()
                                        + " jobs, not 2");
                        check(Game.spaceLevel(server).getBlockState(site[0].pad()).is(ExampleContent.LAUNCH_PAD.get()),
                                "no pad once built");
                        check(!pending(space, site[0].region().id()), "the place is still pending");
                    } catch (GameTestAssertException e) {
                        problem[0] = problem[0] == null ? e.getMessage() : problem[0];
                    }
                    unblock(space, blocker);
                    dropPlan(space, blocker.plan);
                    log.close();
                    clean(server, space, name);
                }))
                .thenExecute(guard(() -> check(problem[0] == null, problem[0])))
                .thenSucceed();
    }

    // Abandon à l'échéance

    /**
     * Une zone que personne ne rend : à l'échéance (réglage {@code siteBuildWaitSeconds}, en secondes réelles) la visite est
     * abandonnée, les visiteurs sont prévenus, et rien ne reste : ni région, ni plan, ni prise. Elle n'abandonne pas avant.
     */
    @GameTest(template = "empty", batch = "sitesGiveUp", timeoutTicks = 3000)
    public static void aPlaceThatCannotStartInTimeIsGivenUpAndLeavesNothing(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService space = space(helper);
        String text = fresh(space, 300);
        String name = nameOf(text);
        StartLog log = new StartLog();
        Sites.Opened[] site = new Sites.Opened[2];
        Boolean[] told = new Boolean[2];
        Box[] zone = new Box[1];
        long[] since = new long[1];
        Blocker blocker = new Blocker();
        String[] problem = new String[1];
        var wait = ExampleConfig.SITE_BUILD_WAIT_SECONDS;
        helper.startSequence()
                .thenExecute(guard(() -> {
                    site[0] = open(server, text);
                    Sites.whenReady(site[0], built -> told[0] = built);
                }))
                .thenWaitUntil(guard(() -> until(helper, told[0] != null, "the first build is not over")))
                .thenExecute(guard(() -> {
                    check(told[0], "the first build failed");
                    zone[0] = interrupted(server, space, log, site[0]);
                    keepLoaded(space, blocker, zone[0]);
                    Cfg.hold(wait, 1);
                }))
                .thenWaitUntil(guard(() -> check(Cfg.settled(), "the settings are not in place yet")))
                .thenWaitUntil(guard(() -> until(helper, Chunks.ready(Game.spaceLevel(server), site[0].pad()),
                        "the chunks of the zone are not loaded yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    block(space, blocker, zone[0], site[0].pad());
                    since[0] = System.nanoTime();
                    site[1] = open(server, text);
                    Sites.whenReady(site[1], built -> told[1] = built);
                }))
                .thenWaitUntil(guard(() -> until(helper, told[1] != null, "the visit was never given up")))
                .thenExecute(guard(() -> {
                    long waited = (System.nanoTime() - since[0]) / 1_000_000;
                    try {
                        check(!told[1], "the visitors were told the place is built");
                        check(waited >= 900, "the visit was given up after " + waited + " ms, before its 1 s");
                        check(leftBy(server, space, name).isEmpty() && strays(space).isEmpty(),
                                "a place given up left: " + leftBy(server, space, name) + " " + strays(space));
                        check(log.placing(Ids.SPACE, site[0].pad(), blocker.job.id()).size() == 1,
                                "a job was started over the zone another job held");
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    Cfg.release(wait);
                    unblock(space, blocker);
                }))
                .thenWaitUntil(guard(() -> check(Cfg.settled(), "the settings are not back yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    dropPlan(space, blocker.plan);
                    log.close();
                    clean(server, space, name);
                    check(problem[0] == null, problem[0]);
                }))
                .thenSucceed();
    }

    // Une pose qui n'aboutit pas

    /**
     * Une pose annulée en route (comme une pose que le moteur fait échouer) : les visiteurs sont prévenus que le lieu n'a pas
     * pu être bâti, et il ne reste ni région, ni plan, ni prise. Posé à 200 blocs par seconde (réglage {@code
     * siteBlocksPerSecond}) pour avoir le temps de l'annuler.
     */
    @GameTest(template = "empty", batch = "sitesPace", timeoutTicks = 3000)
    public static void aPlacementCancelledHalfWayLeavesNothing(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService space = space(helper);
        String text = fresh(space, 350);
        String name = nameOf(text);
        StartLog log = new StartLog();
        Sites.Opened[] site = new Sites.Opened[1];
        Boolean[] told = new Boolean[1];
        String[] problem = new String[1];
        StructureJob<?>[] job = new StructureJob<?>[1];
        helper.startSequence()
                .thenExecute(guard(() -> Cfg.hold(ExampleConfig.SITE_BLOCKS_PER_SECOND, 200)))
                .thenWaitUntil(guard(() -> check(Cfg.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    site[0] = open(server, text);
                    Sites.whenReady(site[0], built -> told[0] = built);
                }))
                .thenWaitUntil(guard(() -> until(helper, !log.placing(Ids.SPACE, site[0].pad()).isEmpty(),
                        "the placement did not start")))
                .thenExecute(guard(() -> {
                    job[0] = log.placing(Ids.SPACE, site[0].pad()).get(0).job();
                    check(job[0].state() == StructureJob.State.QUEUED || job[0].state() == StructureJob.State.RUNNING,
                            "the placement is already " + job[0].state() + ": too late to cancel it");
                    job[0].cancel();
                }))
                .thenWaitUntil(guard(() -> until(helper, told[0] != null, "the visitors were never told")))
                .thenExecute(guard(() -> {
                    try {
                        check(!told[0], "the visitors were told the place is built after its job was cancelled");
                        check(leftBy(server, space, name).isEmpty() && strays(space).isEmpty(),
                                "a place whose job was cancelled left: " + leftBy(server, space, name) + " " + strays(space));
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    Cfg.release(ExampleConfig.SITE_BLOCKS_PER_SECOND);
                }))
                .thenWaitUntil(guard(() -> check(Cfg.settled(), "the settings are not back yet")))
                .thenExecute(guard(() -> {
                    log.close();
                    clean(server, space, name);
                    check(problem[0] == null, problem[0]);
                }))
                .thenSucceed();
    }

    // Un rappel qui lève

    /**
     * Un rappel de {@code whenReady} qui lève ne prive ni les suivants ni le lieu : chaque visiteur est servi, le lieu est
     * marqué bâti et son plan effacé.
     */
    @GameTest(template = "empty", batch = "sitesCallback", timeoutTicks = 3000)
    public static void aVisitorCallbackThatThrowsDoesNotStopTheOthers(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService space = space(helper);
        String text = fresh(space, 400);
        String name = nameOf(text);
        StartLog log = new StartLog();
        Sites.Opened[] site = new Sites.Opened[1];
        Boolean[] told = new Boolean[3];
        String[] problem = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    site[0] = open(server, text);
                    Sites.whenReady(site[0], built -> told[0] = built);
                    Sites.whenReady(site[0], built -> {
                        throw new IllegalStateException("a visitor callback that breaks");
                    });
                    Sites.whenReady(site[0], built -> told[1] = built);
                    Sites.whenReady(site[0], built -> told[2] = built);
                }))
                .thenWaitUntil(guard(() -> until(helper, told[2] != null, "the build is not over")))
                .thenExecute(guard(() -> {
                    try {
                        check(Boolean.TRUE.equals(told[0]), "the visitor before the broken callback was told " + told[0]);
                        check(Boolean.TRUE.equals(told[1]) && Boolean.TRUE.equals(told[2]),
                                "the visitors after the broken callback were told " + told[1] + " and " + told[2]);
                        check(!pending(space, site[0].region().id()), "the place was not marked as built");
                        check(leftBy(server, space, name).equals("region " + site[0].region().id()),
                                "the place left more than its region: " + leftBy(server, space, name));
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    log.close();
                    clean(server, space, name);
                    check(problem[0] == null, problem[0]);
                }))
                .thenSucceed();
    }

    // Les restes d'un arrêt brutal

    /**
     * Un plan de lieu que personne ne bâtit (une pose coupée par un arrêt brutal, une région retirée) et la prise de chunks qu'il
     * portait ne restent pas : {@code forgetExpired} (qui tourne chaque minute, et au premier tick d'un serveur) les efface, et
     * efface aussi le plan d'une région qui expire. Un lieu en train de se bâtir n'est pas touché.
     */
    @GameTest(template = "empty", batch = "sitesSweep", timeoutTicks = 3000)
    public static void thePlanAndChunksOfAnInterruptedBuildAreSwept(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService space = space(helper);
        String text = fresh(space, 450);
        String name = nameOf(text);
        Id orphan = Ids.id("site/" + UUID.randomUUID());
        Sites.Opened[] site = new Sites.Opened[1];
        Boolean[] told = new Boolean[1];
        Region[] expired = new Region[1];
        ChunkHold[] stray = new ChunkHold[1];
        String[] problem = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    space.structures().register(orphan, tiny());
                    UUID gone = UUID.randomUUID();
                    stray[0] = space.chunks().request(Ids.SPACE).chunks(3, 3, 3, 3).owner(gone)
                            .reason("building " + EriniumSpaceExample.ID + ":site/" + gone).hold();
                    // Une région de lieu qui a expiré (sa clé est illisible : personne n'y va), avec son plan.
                    CompoundTag data = new CompoundTag();
                    data.putString("Place", "nothing");
                    data.putDouble("Expires", 0);
                    expired[0] = space.regions().request(Ids.SITE).inSpace(Ids.SPACE, 1, 1).name(Label.literal("expired"))
                            .data(data).create();
                    space.structures().register(Ids.id("site/" + expired[0].id()), tiny());
                    // Et un lieu qui se bâtit en ce moment : celui-là n'est pas un reste.
                    site[0] = open(server, text);
                    Sites.whenReady(site[0], built -> told[0] = built);
                    check(planned(space, site[0].region().id()), "the place being built has no plan");
                    Sites.forgetExpired(server);
                }))
                .thenExecute(guard(() -> {
                    try {
                        check(space.structures().blueprint(orphan).isEmpty(), "the plan of a stopped build is still there");
                        check(space.chunks().get(stray[0].id()).isEmpty(), "the chunks of a stopped build are still held");
                        check(space.regions().get(expired[0].id()).isEmpty(), "the expired place is still there");
                        check(space.structures().blueprint(Ids.id("site/" + expired[0].id())).isEmpty(),
                                "the plan of the expired place is still there");
                        check(planned(space, site[0].region().id()) || told[0] != null,
                                "the plan of the place being built was swept");
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                }))
                .thenWaitUntil(guard(() -> until(helper, told[0] != null, "the place being built is not built")))
                .thenExecute(guard(() -> {
                    try {
                        check(told[0], "the place being built was not built after the sweep");
                    } catch (GameTestAssertException e) {
                        problem[0] = problem[0] == null ? e.getMessage() : problem[0];
                    }
                    clean(server, space, name);
                    space.structures().blueprint(orphan).ifPresent(info -> space.structures().delete(orphan));
                    space.chunks().get(stray[0].id()).ifPresent(hold -> space.chunks().release(hold.id()));
                    space.regions().get(expired[0].id()).ifPresent(region -> space.regions().remove(region.id()));
                    check(problem[0] == null, problem[0]);
                }))
                .thenSucceed();
    }
}
