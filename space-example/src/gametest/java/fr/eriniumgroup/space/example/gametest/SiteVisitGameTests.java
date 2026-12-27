package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.SiteKey;
import fr.eriniumgroup.space.example.content.ExampleContent;
import fr.eriniumgroup.space.example.server.Shuttles;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les visiteurs d'un lieu qui se bâtit : plusieurs à la fois, plusieurs fois, et celui dont la navette est repartie entre-temps.
 * Les essais de {@code SitesGameTests} (paquet du serveur) prouvent le lieu ; ceux-ci prouvent qui y est envoyé.
 */
@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class SiteVisitGameTests {
    private SiteVisitGameTests() {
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

    /** Un astéroïde que personne n'a visité, à partir du rang {@code from}, avec son nom. */
    private static String[] fresh(SpaceService space, int from) {
        Body sun = space.universe().body(Ids.id("sun")).orElseThrow();
        AsteroidField belt = AsteroidField.of(sun).orElseThrow();
        for (int index = from; index < belt.count(); index++) {
            String name = SiteKey.asteroid(sun.id(), index);
            boolean visited = space.regions().all().stream()
                    .anyMatch(r -> r.type().equals(Ids.SITE) && r.data().getString("Place").startsWith(name + "|"));
            if (!visited) {
                return new String[] {name, new SiteKey(name, sun.id(), belt.asteroid(sun.id(), index).orbit()).write()};
            }
        }
        throw new GameTestAssertException("every asteroid from " + from + " was visited");
    }

    private static Destination destination(String[] place) {
        return new Destination(Ids.PLACE, place[1]);
    }

    private static Optional<Region> region(SpaceService space, String name) {
        return space.regions().all().stream()
                .filter(r -> r.type().equals(Ids.SITE) && r.data().getString("Place").startsWith(name + "|"))
                .map(Region.class::cast).findFirst();
    }

    private static boolean built(SpaceService space, String name) {
        return region(space, name).map(r -> !r.data().getBoolean("Pending")).orElse(false);
    }

    private static boolean onASite(SpaceService space, ServerPlayer player) {
        return space.regions().allAt((ServerLevel) player.level(), player.blockPosition()).stream()
                .anyMatch(region -> region.type().equals(Ids.SITE));
    }

    private static void waitTicks(GameTestHelper helper, boolean ok, String what) {
        if (!ok) {
            Chunks.pace(helper.getLevel().getServer());
            throw new GameTestAssertException(what);
        }
    }

    /**
     * Deux joueurs dans deux navettes arrivent au même lieu neuf et sortent ensemble ; l'un utilise le sas une seconde fois
     * pendant la pose. Il n'y a qu'un lieu et qu'une pose, et chacun n'est envoyé qu'une fois, sur le même lieu.
     */
    @GameTest(template = "empty", batch = "siteVisitors", timeoutTicks = 3000)
    public static void twoVisitorsOfANewPlaceAreSentOnceWhenItIsBuilt(GameTestHelper helper) {
        SpaceService space = Trips.space(helper);
        String[] place = fresh(space, 500);
        ServerPlayer first = TestPlayers.connected(helper);
        ServerPlayer second = TestPlayers.connected(helper);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, ExampleContent.LAUNCH_PAD.get().defaultBlockState());
        for (ServerPlayer player : new ServerPlayer[] {first, second}) {
            player.teleportTo(helper.getLevel(), home.getX() + 0.5, home.getY() + 0.5, home.getZ() + 0.5, 0, 0);
            Shuttles.padUsed(player, helper.getLevel(), home, false);
            Trips.leave(helper, player, destination(place));
        }
        StartLog log = new StartLog();
        String[] problem = new String[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> {
                    Trips.arrived(helper, first);
                    Trips.arrived(helper, second);
                }))
                .thenExecute(guard(() -> {
                    Shuttles.airlockUsed(first, false);
                    Shuttles.airlockUsed(second, false);
                    // Le sas encore, pendant la pose : rien de plus ne doit en sortir.
                    Shuttles.airlockUsed(first, false);
                    check(!onASite(space, first) && !onASite(space, second), "a visitor is on the place before it is built");
                }))
                .thenWaitUntil(guard(() -> waitTicks(helper, onASite(space, first) && onASite(space, second),
                        "the two visitors are not on the place yet")))
                .thenExecute(guard(() -> {
                    try {
                        ServerLevel level = (ServerLevel) first.level();
                        check(level == second.level() && level.dimension() == Ids.SPACE_LEVEL, "not both in space");
                        Region of = region(space, place[0]).orElseThrow();
                        check(of.contains(first.blockPosition()) && of.contains(second.blockPosition()),
                                "the visitors are not both on the one place that was made");
                        check(space.regions().all().stream().filter(r -> r.type().equals(Ids.SITE)
                                && r.data().getString("Place").startsWith(place[0] + "|")).count() == 1,
                                "the place has several regions");
                        check(log.placing(Ids.SPACE, first.blockPosition().west()).size() == 1,
                                "the place was built " + log.placing(Ids.SPACE, first.blockPosition().west()).size()
                                        + " times");
                        check(built(space, place[0]), "the place is still pending");
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    log.close();
                    region(space, place[0]).ifPresent(r -> space.regions().remove(r.id()));
                    helper.getLevel().getServer().getPlayerList().remove(first);
                    helper.getLevel().getServer().getPlayerList().remove(second);
                }))
                .thenExecute(guard(() -> check(problem[0] == null, problem[0])))
                .thenSucceed();
    }

    /**
     * Un passager dont la navette est repartie pendant la pose n'est pas envoyé sur le lieu quand il est fini : la navette n'est
     * plus là où il est sorti (même règle que pour l'entrée dans une atmosphère).
     */
    @GameTest(template = "empty", batch = "siteLeavers", timeoutTicks = 3000)
    public static void aPassengerWhoseShuttleLeftIsNotSentToTheSite(GameTestHelper helper) {
        SpaceService space = Trips.space(helper);
        String[] place = fresh(space, 550);
        String[] elsewhere = fresh(space, 580);
        ServerPlayer player = TestPlayers.connected(helper);
        BlockPos home = helper.absolutePos(new BlockPos(9, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, ExampleContent.LAUNCH_PAD.get().defaultBlockState());
        player.teleportTo(helper.getLevel(), home.getX() + 0.5, home.getY() + 0.5, home.getZ() + 0.5, 0, 0);
        Shuttles.padUsed(player, helper.getLevel(), home, false);
        Trips.leave(helper, player, destination(place));
        String[] problem = new String[1];
        helper.startSequence()
                .thenWaitUntil(guard(() -> Trips.arrived(helper, player)))
                .thenExecute(guard(() -> {
                    Shuttles.airlockUsed(player, false);
                    check(region(space, place[0]).isPresent() && !built(space, place[0]),
                            "the place is not being built after the airlock was used");
                    // La navette repart avant la fin de la pose.
                    Trips.leave(helper, player, destination(elsewhere));
                }))
                .thenWaitUntil(guard(() -> {
                    Trips.arrived(helper, player);
                    waitTicks(helper, built(space, place[0]), "the place is not built yet");
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    try {
                        check(!onASite(space, player), "the passenger was sent to a place his shuttle had left");
                        check(Shuttles.boarded(player).isPresent(), "the passenger is no longer aboard his shuttle");
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    region(space, place[0]).ifPresent(r -> space.regions().remove(r.id()));
                    helper.getLevel().getServer().getPlayerList().remove(player);
                }))
                .thenExecute(guard(() -> check(problem[0] == null, problem[0])))
                .thenSucceed();
    }
}
