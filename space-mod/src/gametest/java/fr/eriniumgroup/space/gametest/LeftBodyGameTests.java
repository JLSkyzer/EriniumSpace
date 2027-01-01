package fr.eriniumgroup.space.gametest;

import static fr.eriniumgroup.space.gametest.WreckGameTests.apart;
import static fr.eriniumgroup.space.gametest.WreckGameTests.causes;
import static fr.eriniumgroup.space.gametest.WreckGameTests.cell;
import static fr.eriniumgroup.space.gametest.WreckGameTests.craft;
import static fr.eriniumgroup.space.gametest.WreckGameTests.ground;
import static fr.eriniumgroup.space.gametest.WreckGameTests.held;
import static fr.eriniumgroup.space.gametest.WreckGameTests.sky;
import static fr.eriniumgroup.space.gametest.WreckGameTests.vessels;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.LeftBody;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.fleet.Embodiment;
import fr.eriniumgroup.space.core.fleet.Stray;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.gametest.DockingGameTests.Said;
import fr.eriniumgroup.space.gametest.IntegrityGameTests.Site;
import fr.eriniumgroup.space.server.Fleets;
import fr.eriniumgroup.space.server.SpaceServer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Les engins restés dans les mondes et que plus aucun véhicule ne mène : lesquels le moteur tient, et comment on les libère ou
 * les oublie. Chaque essai a son lot : il redémarre la flotte, et attend qu'un engin se décharge.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class LeftBodyGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    private static final Id OVERWORLD = Id.parse("minecraft:overworld");
    private static final Id ZONE = new Id(EriniumSpace.ID, "test_zone");
    private static final Id DUPLICATE = new Id(EriniumSpace.ID, "duplicate");
    private static final Id REPLACED = new Id(EriniumSpace.ID, "replaced");
    private static final Destination MOON = Destination.orbit(Id.parse("eriniumspace:moon"));
    /** Là où l'on met un second exemplaire dans la zone de vol, loin de la première case. */
    private static final BlockPos ELSEWHERE = new BlockPos(8, 128, 8);

    private LeftBodyGameTests() {
    }

    private interface Step {
        void run(Site site, AxionBodyGameTests.Site ground, UUID key);
    }

    private static Optional<LeftBody> left(GameTestHelper helper, UUID key, Id world) {
        return vessels(helper).leftBodies().stream()
                .filter(body -> body.key().equals(key) && body.at().dimension().equals(world)).findFirst();
    }

    /** Vérifie ce que le service dit de cet engin, et ce qui le retient en vrai. */
    private static void listed(Site site, UUID key, Id world, Optional<Id> cause, boolean loaded, String when) {
        LeftBody body = left(site.helper, key, world).orElse(null);
        site.check(body != null, when + ", it is not among the craft left behind");
        site.same(cause, body.heldBy(), when + ", what is said to hold it");
        site.same(loaded, body.loaded(), when + ", whether it is said to be there");
    }

    /**
     * Un engin au nom d'un véhicule que personne ne connaît, comme dans des mondes recopiés sans les données du moteur, puis
     * déchargé et rechargé.
     *
     * @param here ce qu'on vérifie une fois que le moteur l'a vu
     * @param away ce qu'on fait pendant qu'il n'est pas là
     * @param back ce qu'on vérifie à son retour
     */
    private static void unknown(Site site, int number, Step here, Step away, Step back) {
        alone(site, number, true, here, away, back);
    }

    /** @param marked faux pour un engin qui ne dit être à personne, comme ceux que les mods donnent à leurs véhicules */
    private static void alone(Site site, int number, boolean marked, Step here, Step away, Step back) {
        GameTestHelper helper = site.helper;
        AxionBodyGameTests.Site ground = ground(site, number);
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    ground.floor();
                    WorldPos at = ground.at(0);
                    Assembly craft = AxionApi.get().assemblies().spawn(ground.level, AxionBodyGameTests.BUGGY,
                            new Vec3(at.position().x(), at.position().y(), at.position().z()), new Quaternionf());
                    if (marked) {
                        craft.customData().put(EriniumSpace.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
                    }
                    key[0] = craft.id();
                    site.left.add(() -> craft(key[0]).ifPresent(Assembly::remove));
                }))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    here.run(site, ground, key[0]);
                    ground.unforce();
                }))
                .thenWaitUntil(() -> ground.gone(key[0]))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    away.run(site, ground, key[0]);
                    ground.force();
                }))
                .thenWaitUntil(ground::loaded)
                .thenIdle(60)
                .thenExecute(site.step(() -> back.run(site, ground, key[0])))
                .thenExecute(site::close).thenSucceed();
    }

    // À qui il est

    /** Personne ne le réclame et toutes les fiches se lisent : il est libre, et sa place est connue. */
    @GameTest(template = "empty", batch = "left_unknown", timeoutTicks = 2000)
    public static void aCraftWhoseRecordIsNowhereIsFree(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        unknown(new Site(helper, "left_unknown"), 119, (site, ground, key) -> {
            site.same(List.of(), causes(key), "what holds a craft nobody claims");
            listed(site, key, OVERWORLD, Optional.empty(), true, "when it shows up");
        }, (site, ground, key) -> {
            listed(site, key, OVERWORLD, Optional.empty(), false, "once it is unloaded");
            SpaceServer.get().restartVessels();
        }, (site, ground, key) -> {
            site.same(List.of(), causes(key), "what holds it once it is back");
            listed(site, key, OVERWORLD, Optional.empty(), true, "after a restart");
        });
    }

    /** Une fiche ne se lit pas, et c'est peut-être la sienne : il est tenu. Libéré, il l'est pour de bon. */
    @GameTest(template = "empty", batch = "left_freed", timeoutTicks = 2000)
    public static void aCraftThatIsFreedStaysFree(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site freed = new Site(helper, "left_freed");
        freed.left.add(Fleets.unreadable());
        unknown(freed, 120, (site, ground, key) -> {
            site.same(List.of("eriniumspace:duplicate"), causes(key), "what holds a craft whose record may be the unreadable one");
            listed(site, key, OVERWORLD, Optional.of(DUPLICATE), true, "when it shows up");
            site.check(!vessels(helper).freeBody(key, ZONE), "a craft that is in another world was said to be freed");
            site.check(!vessels(helper).freeBody(UUID.randomUUID(), OVERWORLD), "a craft nobody knows was said to be freed");
            site.givingUp(() -> vessels(helper).freeBody(key, OVERWORLD));
            site.same(List.of("eriniumspace:duplicate"), causes(key), "what holds it once its batch is given up");
            site.check(vessels(helper).freeBody(key, OVERWORLD), "it was not freed");
            site.same(List.of(), causes(key), "what holds it once it is freed");
            listed(site, key, OVERWORLD, Optional.empty(), true, "once it is freed");
            site.check(vessels(helper).freeBody(key, OVERWORLD), "a free craft is not free any more");
        }, (site, ground, key) -> SpaceServer.get().restartVessels(), (site, ground, key) -> {
            site.same(List.of(), causes(key), "what holds it once it is back, after a restart");
            listed(site, key, OVERWORLD, Optional.empty(), true, "after a restart");
        });
    }

    /** Un fichier de la sauvegarde s'est abîmé : la fiche de son véhicule y était peut-être. */
    @GameTest(template = "empty", batch = "left_damaged", timeoutTicks = 2000)
    public static void aCraftWhoseRecordMayBeInADamagedFileIsHeld(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site damaged = new Site(helper, "left_damaged");
        damaged.left.add(Fleets.damagedFile());
        unknown(damaged, 134, (site, ground, key) -> {
            site.same(List.of("eriniumspace:duplicate"), causes(key), "what holds a craft whose record may be in a damaged file");
            listed(site, key, OVERWORLD, Optional.of(DUPLICATE), true, "when it shows up");
        }, (site, ground, key) -> {
        }, (site, ground, key) -> site.same(List.of("eriniumspace:duplicate"), causes(key), "what holds it once it is back"));
    }

    /** Libéré pendant qu'il n'est pas là, il garde dans sa sauvegarde ce qui le tenait : c'est levé à son retour. */
    @GameTest(template = "empty", batch = "left_freed_away", timeoutTicks = 2000)
    public static void aCraftIsFreedWhileItIsAway(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site freed = new Site(helper, "left_freed_away");
        freed.left.add(Fleets.unreadable());
        unknown(freed, 121, (site, ground, key) -> site.same(List.of("eriniumspace:duplicate"), causes(key),
                "what holds a craft whose record may be the unreadable one"), (site, ground, key) -> {
            site.check(vessels(helper).freeBody(key, OVERWORLD), "it was not freed");
            SpaceServer.get().restartVessels();
        }, (site, ground, key) -> site.same(List.of(), causes(key), "what holds it once it is back"));
    }

    // Donné à un véhicule

    /** Donne cet engin à un véhicule neuf posé là, par le fournisseur d'un mod, avec un habillage que le moteur tient aussi. */
    private static void given(Site site, AxionBodyGameTests.Site ground, UUID key) {
        VesselService vessels = vessels(site.helper);
        UUID taker = vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME)).create().id();
        site.left.add(() -> vessels(site.helper).remove(taker));
        TestDrone body = TestDrone.keyed(ground.at(0));
        body.key = key;
        body.hold(DUPLICATE);
        body.hold(REPLACED);
        TestDrone.GIVEN.put(taker, body);
        vessels.land(taker, HOME, Surface.MAIN, ground.at(0));
        site.same(Optional.<VesselBody>of(body), vessels.bodyOf(taker), "the body of the one that took it");
        site.same(Set.of(), body.holds, "what holds the body a mod gives to a vessel");
        site.check(left(site.helper, key, OVERWORLD).isEmpty(), "a vessel has it, and it is among the craft left behind");
    }

    /** Un engin tenu qu'un mod donne à un véhicule est à quelqu'un : plus rien ne le tient. */
    @GameTest(template = "empty", batch = "left_given", timeoutTicks = 2000)
    public static void aCraftGivenToAVesselIsHeldByNothing(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site taken = new Site(helper, "left_given");
        taken.left.add(Fleets.unreadable());
        unknown(taken, 122, (site, ground, key) -> {
            site.same(List.of("eriniumspace:duplicate"), causes(key), "what holds it before");
            given(site, ground, key);
            site.same(List.of(), causes(key), "what holds a craft that was given to a vessel");
        }, (site, ground, key) -> {
        }, (site, ground, key) -> site.same(List.of(), causes(key), "what holds it once it is back"));
    }

    /** De même s'il n'était pas chargé à ce moment-là. */
    @GameTest(template = "empty", batch = "left_given_away", timeoutTicks = 2000)
    public static void aCraftGivenWhileItIsAwayIsHeldByNothing(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Site taken = new Site(helper, "left_given_away");
        taken.left.add(Fleets.unreadable());
        // Le véhicule qui le reçoit est posé ailleurs, là où c'est chargé.
        AxionBodyGameTests.Site other = ground(taken, 132);
        unknown(taken, 123, (site, ground, key) -> site.same(List.of("eriniumspace:duplicate"), causes(key), "what holds it before"),
                (site, ground, key) -> given(site, other, key),
                (site, ground, key) -> site.same(List.of(), causes(key), "what holds a craft that was given to a vessel"));
    }

    // Disparu

    /** Un corps disparu sans qu'on l'ait dit détruit tient sa case ; oublié, il la rend. Un corps qui est là ne s'oublie pas. */
    @GameTest(template = "empty", batch = "left_forgotten", timeoutTicks = 600)
    public static void aBodyThatVanishedGivesItsCellBack(GameTestHelper helper) {
        Site site = new Site(helper, "left_forgotten");
        FlightGameTests.Sky sky = sky(site, 22);
        UUID first = sky.craft(TestDrone.KEPT);
        sky.fly(first, sky.offset(0));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(TestDrone.CRAFTS.containsKey(first), "no body yet"))
                .thenExecute(site.step(() -> {
                    site.stopTime();
                    sky.vessels.travel(first, MOON);
                }))
                .thenIdle(5)
                .thenExecute(site.step(() -> {
                    TestDrone drone = sky.drone(first);
                    sky.vessels.wreck(first);
                    site.check(left(helper, first, ZONE).isEmpty(), "a wreck still waits for it, and it is among the craft left behind");
                    sky.vessels.remove(first);
                    // Un corps sans clé se reconnaît à son véhicule.
                    listed(site, first, ZONE, Optional.empty(), true, "once the wreck is removed");
                    site.check(!sky.vessels.forgetBody(first, ZONE), "a body that is there was forgotten");
                    drone.asleep = true;
                    listed(site, first, ZONE, Optional.empty(), false, "once it is gone");
                    apart(site, sky, drone.location(), "before it is forgotten");
                    site.check(!sky.vessels.forgetBody(first, OVERWORLD), "a body that was in another world was forgotten");
                    site.check(sky.vessels.forgetBody(first, ZONE), "it was not forgotten");
                    site.check(left(helper, first, ZONE).isEmpty(), "it is still among the craft left behind");
                    site.near(drone.location().position(), cell(sky).position(), "the place it had");
                    site.check(!sky.vessels.forgetBody(first, ZONE), "it was forgotten twice");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Oublié à tort, un engin qui n'est au nom de personne n'est pas noté de nouveau : rien ne doit donc plus le tenir. */
    @GameTest(template = "empty", batch = "left_unmarked", timeoutTicks = 2000)
    public static void anUnmarkedCraftForgottenTooEarlyIsHeldByNothing(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        alone(new Site(helper, "left_unmarked"), 139, false, (site, ground, key) -> {
            // L'ancien corps du véhicule d'un mod, remplacé, puis revenu : sa cause est dans sa propre sauvegarde.
            craft(key).orElseThrow().freeze(DUPLICATE.toString());
            craft(key).orElseThrow().freeze(REPLACED.toString());
            Fleets.kept().putAside(key, new Stray(ground.at(0), REPLACED));
            SpaceServer.get().restartVessels();
            listed(site, key, OVERWORLD, Optional.of(REPLACED), true, "a craft that was replaced");
            site.same(Set.of(DUPLICATE.toString(), REPLACED.toString()), Set.copyOf(causes(key)), "what holds it");
        }, (site, ground, key) -> {
            site.check(vessels(helper).forgetBody(key, OVERWORLD), "it was not forgotten");
        }, (site, ground, key) -> {
            site.same(List.of(), causes(key), "what holds it once it is back");
            site.check(left(helper, key, OVERWORLD).isEmpty(), "a craft in the name of nobody is among those left behind");
        });
    }

    // Le corps d'un mod

    /** Le corps d'un mod, introuvable puis remplacé par la réparation de son véhicule : il est à personne, tenu par son mod. */
    private static void replaced(Site site, int number, Step then) {
        GameTestHelper helper = site.helper;
        AxionBodyGameTests.Site ground = ground(site, number);
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> ground.land(TestDeclarations.LASTING)))
                .thenWaitUntil(() -> helper.assertTrue(ground.vessels.bodyOf(ground.id).isPresent(), "no body yet"))
                .thenExecute(site.step(() -> {
                    key[0] = ground.vessel().bodyKey().orElseThrow();
                    TestDeclarations.LOST.add(ground.id);
                    site.left.add(() -> {
                        TestDeclarations.LOST.remove(ground.id);
                        TestDeclarations.BACK.remove(key[0]);
                        TestDeclarations.failing = null;
                        vessels(helper).forgetBody(key[0], OVERWORLD);
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(ground.vessel().bodyMissing(), "still waiting for it"))
                .thenExecute(site.step(() -> {
                    TestDeclarations.LOST.remove(ground.id);
                    ground.vessels.repair(ground.id);
                    site.check(TestDeclarations.REPLACED.contains(key[0]), "its provider was not told that it is replaced");
                    listed(site, key[0], OVERWORLD, Optional.of(REPLACED), false, "once it is replaced");
                    then.run(site, ground, key[0]);
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Le mod immobilise l'ancien corps à son retour, comme on le lui a demandé : libéré, il doit l'apprendre pour le lâcher. */
    @GameTest(template = "empty", batch = "left_mod_freed", timeoutTicks = 1200)
    public static void theProviderOfAFreedBodyIsTold(GameTestHelper helper) {
        replaced(new Site(helper, "left_mod_freed"), 137, (site, ground, key) -> {
            // Ceux qui lèvent n'empêchent ni de libérer, ni de le dire aux autres.
            TestDeclarations.failing = key;
            site.givingUp(() -> vessels(helper).freeBody(key, OVERWORLD));
            site.check(!TestDeclarations.FREED.containsKey(key), "its provider was told, and the batch was given up");
            site.batch(() -> {
                site.check(vessels(helper).freeBody(key, OVERWORLD), "it was not freed");
                site.check(!TestDeclarations.FREED.containsKey(key), "its provider was told before the batch was done");
            });
            site.same(Optional.of(OVERWORLD), Optional.ofNullable(TestDeclarations.FREED.get(key)),
                    "where its provider knows that it is free");
            listed(site, key, OVERWORLD, Optional.empty(), false, "once it is freed");
        });
    }

    /** Seul son fournisseur sait que le corps d'un mod est revenu : il est dit là, et n'est pas oublié. */
    @GameTest(template = "empty", batch = "left_mod_there", timeoutTicks = 1200)
    public static void theBodyOfAModThatIsThereIsNotForgotten(GameTestHelper helper) {
        replaced(new Site(helper, "left_mod_there"), 138, (site, ground, key) -> {
            TestDeclarations.failing = key;
            TestDeclarations.BACK.put(key, OVERWORLD);
            listed(site, key, OVERWORLD, Optional.of(REPLACED), true, "once it is back");
            site.check(!vessels(helper).forgetBody(key, OVERWORLD), "a body that is there was forgotten");
            listed(site, key, OVERWORLD, Optional.of(REPLACED), true, "once it was asked to be forgotten");
            TestDeclarations.BACK.put(key, ZONE);
            listed(site, key, OVERWORLD, Optional.of(REPLACED), false, "once it is in another world");
            TestDeclarations.BACK.remove(key);
            site.check(vessels(helper).forgetBody(key, OVERWORLD), "it was not forgotten once it is gone");
            site.check(left(helper, key, OVERWORLD).isEmpty(), "it is still among the craft left behind");
        });
    }

    // La commande

    private static boolean heard(Said source, String... words) {
        String all = String.join("\n", source.said);
        return Stream.of(words).allMatch(all::contains);
    }

    /** Vrai si la liste montre cela, à quelque page que ce soit : d'autres essais laissent des engins. */
    private static boolean shown(Said source, String... words) {
        for (int page = 1;; page++) {
            source.said.clear();
            source.run("space craft list " + page);
            if (heard(source, words)) {
                return true;
            }
            if (!heard(source, "(/space craft list " + (page + 1) + ")")) {
                return false;
            }
        }
    }

    /** Un opérateur liste les engins laissés, les libère et les oublie, un par un ou tous. */
    @GameTest(template = "empty", batch = "left_command", timeoutTicks = 2000)
    public static void anOperatorFreesAndForgetsThem(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Said operator = new Said(helper.getLevel().getServer(), 3);
        Said player = new Said(helper.getLevel().getServer(), 2);
        Site asked = new Site(helper, "left_command");
        asked.left.add(Fleets.unreadable());
        List<UUID> absent = List.of(UUID.randomUUID(), UUID.randomUUID());
        unknown(asked, 124, (site, ground, key) -> {
            WorldPos far = new WorldPos(OVERWORLD, new Vec3d(300_000, 90, 0), Quat.IDENTITY);
            site.same(0, player.run("space craft free all"), "what a player without the permission may do");
            site.check(operator.run("space craft list") >= 1 && shown(operator, key.toString(), "eriniumspace:duplicate"),
                    "the list does not show it: " + operator.said);
            site.same(1, operator.run("space craft free " + key), "the answer to one that is freed");
            site.same(List.of(), causes(key), "what holds it once it is freed");
            site.same(0, operator.run("space craft forget " + key), "the answer about one that is there");
            site.check(left(helper, key, OVERWORLD).isPresent(), "a craft that is there was forgotten");
            site.same(0, operator.run("space craft free " + UUID.randomUUID()), "the answer about one nobody knows");
            // Le même engin dans deux mondes : il faut dire lequel.
            absent.forEach(body -> Fleets.kept().putAside(body, new Stray(far, REPLACED)));
            Fleets.kept().putCopy(absent.get(0), new Stray(new WorldPos(ZONE, far.position(), Quat.IDENTITY), DUPLICATE));
            SpaceServer.get().restartVessels();
            operator.said.clear();
            site.same(0, operator.run("space craft free " + absent.get(0)), "the answer about one that is in two worlds");
            site.check(heard(operator, "minecraft:overworld", "eriniumspace:test_zone"), "it does not say which: " + operator.said);
            site.same(1, operator.run("space craft free " + absent.get(0) + " eriniumspace:test_zone"), "the answer once it is told");
            listed(site, absent.get(0), ZONE, Optional.empty(), false, "once it is told which");
            listed(site, absent.get(0), OVERWORLD, Optional.of(REPLACED), false, "the other one");
            site.check(operator.run("space craft free all") >= 2, "how many were freed: " + operator.said);
            site.check(vessels(helper).leftBodies().stream().allMatch(body -> body.heldBy().isEmpty()), "some are still held");
            site.check(operator.run("space craft forget all") >= 3, "how many were forgotten: " + operator.said);
            listed(site, key, OVERWORLD, Optional.empty(), true, "once those that are gone are forgotten");
            site.check(vessels(helper).leftBodies().stream().allMatch(LeftBody::loaded), "some that are gone are still listed");
        }, (site, ground, key) -> site.same(1, operator.run("space craft forget " + key + " minecraft:overworld"),
                "the answer about one that is not there"), (site, ground, key) -> listed(site, key, OVERWORLD, Optional.of(DUPLICATE),
                        true, "forgotten too early, once it is back"));
    }

    // Deux exemplaires

    /** Un engin et son second exemplaire, mis dans la zone de vol comme relu du disque. */
    private static final class Twins {
        final Site site;
        final GameTestHelper helper;
        final AxionBodyGameTests.Site ground;
        final FlightGameTests.Sky sky;
        private final Chunks.Await wait;
        private CompoundTag tag;
        UUID vessel;
        UUID key;
        Entity copy;

        Twins(GameTestHelper helper, String name, int number) {
            this.helper = helper;
            this.site = new Site(helper, name);
            this.ground = ground(site, number);
            this.sky = sky(site, 22);
            this.wait = new Chunks.Await(helper);
        }

        /** L'engin posé, et le lieu du second chargé. */
        GameTestSequence start() {
            return helper.startSequence()
                    .thenWaitUntil(ground::loaded)
                    .thenExecute(site.step(() -> {
                        ground.land(TestDeclarations.CRAFT);
                        sky.level.setChunkForced(0, 0, true);
                        site.left.add(() -> sky.level.setChunkForced(0, 0, false));
                    }))
                    .thenWaitUntil(ground::embodied)
                    .thenWaitUntil(() -> wait.until(sky.level, List.of(ELSEWHERE)))
                    .thenIdle(20)
                    .thenExecute(site.step(() -> {
                        key = ground.body().key().orElseThrow();
                        // La flotte redémarre en chemin : l'essai retire lui-même le véhicule.
                        vessel = ground.id;
                        ground.id = null;
                        site.left.add(() -> vessels(helper).get(vessel).ifPresent(left -> vessels(helper).remove(vessel)));
                        keep(craft(key).orElseThrow().entity());
                    }));
        }

        private void keep(Entity craft) {
            tag = new CompoundTag();
            site.check(craft.save(tag), "the craft cannot be saved");
        }

        /** L'engin n'est plus chargé. */
        GameTestSequence unloaded(GameTestSequence after) {
            return after.thenExecute(ground::unforce).thenWaitUntil(() -> ground.gone(key)).thenIdle(12);
        }

        /** Ne laisse aucun engin derrière l'essai : la liste des suivants ne se remplit pas. */
        void finish(GameTestSequence after) {
            after.thenExecute(ground::force).thenWaitUntil(ground::loaded).thenIdle(30)
                    .thenExecute(site.step(() -> {
                        vessels(helper).get(vessel).ifPresent(left -> vessels(helper).remove(vessel));
                        Stream.of(ground.level, sky.level).map(level -> level.getEntity(key)).filter(Objects::nonNull)
                                .forEach(Entity::discard);
                    }))
                    .thenIdle(12)
                    .thenExecute(site.step(() -> vessels(helper).leftBodies().stream().filter(body -> body.key().equals(key))
                            .forEach(body -> site.check(vessels(helper).forgetBody(key, body.at().dimension()),
                                    "an engine craft is still there: " + body))))
                    .thenExecute(site::close).thenSucceed();
        }

        void show() {
            copy = EntityType.loadEntityRecursive(tag, sky.level, entity -> {
                entity.moveTo(ELSEWHERE.getX(), ELSEWHERE.getY(), ELSEWHERE.getZ());
                return entity;
            });
            site.check(copy != null, "no copy");
            Entity shown = copy;
            site.left.add(shown::discard);
            sky.level.addLegacyChunkEntities(Stream.of(shown));
        }

        /** Décharge le second exemplaire seul, tel qu'il est. */
        void hide() {
            keep(copy);
            copy.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        }

        Embodiment link() {
            return Fleets.kept().get(vessel).orElseThrow().embodiment();
        }

        /** Le second exemplaire est là, gardé comme un engin dont on ne sait pas à qui il est. */
        void kept(String when) {
            site.check(copy.isAlive() && !copy.isRemoved(), when + ", the second copy was erased");
            listed(site, key, ZONE, Optional.of(DUPLICATE), true, when);
            site.same(List.of("eriniumspace:duplicate"), WreckGameTests.held(copy), when + ", what holds the second copy");
        }
    }

    /** Au premier passage après un redémarrage, seul le second exemplaire est chargé : il n'est pas pris pour l'engin. */
    @GameTest(template = "empty", batch = "left_twin_restart", timeoutTicks = 2400)
    public static void aSecondCopySeenFirstAfterARestartIsNotTheCraft(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Twins twins = new Twins(helper, "left_twin_restart", 125);
        Site site = twins.site;
        twins.finish(twins.unloaded(twins.start().thenExecute(site.step(() -> vessels(helper).wreck(twins.vessel))))
                .thenExecute(site.step(() -> {
                    twins.show();
                    SpaceServer.get().restartVessels();
                }))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    site.same(OVERWORLD, twins.link().at().dimension(), "where the wreck says its craft is");
                    site.same(List.of("eriniumspace:duplicate"), held(twins.copy), "what holds the second copy");
                    listed(site, twins.key, ZONE, Optional.of(DUPLICATE), true, "the second copy");
                    twins.ground.force();
                }))
                .thenWaitUntil(twins.ground::loaded)
                .thenIdle(60)
                .thenExecute(site.step(() -> {
                    site.same(List.of(), held(twins.ground.level.getEntity(twins.key)), "what holds the craft the wreck left");
                    site.same(List.of("eriniumspace:duplicate"), held(twins.copy), "what holds the second copy, once both are there");
                    vessels(helper).repair(twins.vessel);
                    site.same(Optional.of(OVERWORLD), vessels(helper).bodyOf(twins.vessel).map(body -> body.location().dimension()),
                            "where its body is once it is repaired");
                })));
    }

    /** De même d'un engin que plus aucun véhicule n'a : sa place reste celle qu'on lui connaît. */
    @GameTest(template = "empty", batch = "left_twin_stray", timeoutTicks = 2400)
    public static void aSecondCopySeenFirstAfterARestartDoesNotMoveACraftThatIsNobodys(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Twins twins = new Twins(helper, "left_twin_stray", 126);
        Site site = twins.site;
        twins.finish(twins.unloaded(twins.start().thenExecute(site.step(() -> {
            vessels(helper).wreck(twins.vessel);
            vessels(helper).remove(twins.vessel);
        })))
                .thenExecute(site.step(() -> {
                    twins.show();
                    SpaceServer.get().restartVessels();
                }))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    listed(site, twins.key, OVERWORLD, Optional.empty(), false, "the craft");
                    listed(site, twins.key, ZONE, Optional.of(DUPLICATE), true, "the second copy");
                    site.same(List.of("eriniumspace:duplicate"), held(twins.copy), "what holds the second copy");
                    // L'un libéré, l'autre ne change pas ; oublié, il ne reste que celui qui est là.
                    site.check(vessels(helper).freeBody(twins.key, ZONE), "the second copy was not freed");
                    site.same(List.of(), held(twins.copy), "what holds the second copy once it is freed");
                    listed(site, twins.key, OVERWORLD, Optional.empty(), false, "the craft, once its copy is freed");
                    site.check(vessels(helper).forgetBody(twins.key, OVERWORLD), "the craft that is gone was not forgotten");
                    twins.hide();
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    listed(site, twins.key, ZONE, Optional.empty(), false, "the second copy, once unloaded");
                    SpaceServer.get().restartVessels();
                    twins.show();
                }))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    site.same(List.of(), held(twins.copy), "what holds the second copy once it is back, after a restart");
                    listed(site, twins.key, ZONE, Optional.empty(), true, "the second copy, once it is back");
                    twins.ground.force();
                }))
                .thenWaitUntil(twins.ground::loaded)
                .thenIdle(60)
                .thenExecute(site.step(() -> {
                    // Oublié à tort : il est noté de nouveau, et un autre exemplaire porte sa clé.
                    listed(site, twins.key, OVERWORLD, Optional.of(DUPLICATE), true, "the craft forgotten too early");
                    site.same(List.of("eriniumspace:duplicate"), held(twins.ground.level.getEntity(twins.key)),
                            "what holds the craft forgotten too early");
                    site.same(List.of(), held(twins.copy), "what holds the second copy once both are there");
                    twins.copy.discard();
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    site.check(left(helper, twins.key, ZONE).isEmpty(), "it is destroyed, and still among the craft left behind");
                    listed(site, twins.key, OVERWORLD, Optional.of(DUPLICATE), true, "the other one, once its copy is destroyed");
                })));
    }

    /**
     * L'engin d'une épave a changé de monde juste avant un arrêt brutal, et la sauvegarde ne le sait pas : il est tenu comme un
     * second exemplaire. Libéré, c'est lui que la réparation reprend.
     */
    @GameTest(template = "empty", batch = "left_twin_honest", timeoutTicks = 2400)
    public static void theOnlyCopyOnceFreedIsTheCraftOfTheWreck(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Twins twins = new Twins(helper, "left_twin_honest", 127);
        Site site = twins.site;
        twins.finish(twins.unloaded(twins.start().thenExecute(site.step(() -> vessels(helper).wreck(twins.vessel))))
                .thenExecute(site.step(() -> {
                    twins.show();
                    SpaceServer.get().restartVessels();
                }))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    site.same(List.of("eriniumspace:duplicate"), held(twins.copy), "what holds the only copy");
                    site.check(vessels(helper).freeBody(twins.key, ZONE), "it was not freed");
                    site.same(List.of(), held(twins.copy), "what holds the only copy once it is freed");
                    site.same(ZONE, twins.link().at().dimension(), "where the wreck says its craft is");
                    listed(site, twins.key, OVERWORLD, Optional.empty(), false, "the place it had");
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    site.same(List.of(), held(twins.copy), "what holds it later");
                    vessels(helper).repair(twins.vessel);
                    site.same(Optional.of(ZONE), vessels(helper).bodyOf(twins.vessel).map(body -> body.location().dimension()),
                            "where its body is once it is repaired");
                })));
    }

    /**
     * Un véhicule réparé attend son engin là où on le sait, et cette place est chargée depuis un moment : il n'y est pas. Celui
     * qui est tenu ailleurs est le seul, donc le sien ; un neuf l'aurait laissé à personne, avec sa cargaison.
     */
    @GameTest(template = "empty", batch = "left_twin_search", timeoutTicks = 2400)
    public static void aRepairThatSearchedInVainTakesTheOneThatIsHeld(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Twins twins = new Twins(helper, "left_twin_search", 133);
        Site site = twins.site;
        twins.finish(twins.unloaded(twins.start().thenExecute(site.step(() -> {
            vessels(helper).wreck(twins.vessel);
            WorldPos noted = new WorldPos(ZONE, new Vec3d(ELSEWHERE.getX(), ELSEWHERE.getY(), ELSEWHERE.getZ()), Quat.IDENTITY);
            Fleets.rewrite(twins.vessel, vessel -> vessel.withBody(vessel.embodiment().moved(noted)));
        })))
                .thenExecute(twins.ground::force)
                .thenWaitUntil(twins.ground::loaded)
                .thenIdle(60)
                .thenExecute(site.step(() -> {
                    site.same(List.of("eriniumspace:duplicate"), causes(twins.key), "what holds a craft that is not where it was left");
                    listed(site, twins.key, OVERWORLD, Optional.of(DUPLICATE), true, "a craft that is not where it was left");
                    vessels(helper).repair(twins.vessel);
                }))
                .thenIdle(60)
                .thenExecute(site.step(() -> site.check(vessels(helper).bodyOf(twins.vessel).isEmpty(),
                        "it took one before its own had the time to come back")))
                .thenIdle(80)
                .thenExecute(site.step(() -> {
                    site.same(Optional.of(twins.key), vessels(helper).bodyOf(twins.vessel).flatMap(VesselBody::key),
                            "the craft it has once it has searched");
                    site.same(List.of(), causes(twins.key), "what holds it then");
                    site.check(left(helper, twins.key, OVERWORLD).isEmpty(), "it is still among the craft left behind");
                })));
    }

    /** Le second exemplaire de l'engin d'un véhicule sain se libère aussi, et le véhicule garde le sien. */
    @GameTest(template = "empty", batch = "left_twin_healthy", timeoutTicks = 2400)
    public static void theFreedCopyOfAHealthyVesselStaysFree(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Twins twins = new Twins(helper, "left_twin_healthy", 128);
        Site site = twins.site;
        Runnable own = () -> {
            site.same(Optional.of(OVERWORLD), vessels(helper).bodyOf(twins.vessel).map(body -> body.location().dimension()),
                    "where the body of the vessel is");
            site.same(List.of(), held(twins.ground.level.getEntity(twins.key)), "what holds its own craft");
        };
        twins.finish(twins.start()
                .thenExecute(site.step(twins::show))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    own.run();
                    site.same(List.of("eriniumspace:duplicate"), held(twins.copy), "what holds the second copy");
                    listed(site, twins.key, ZONE, Optional.of(DUPLICATE), true, "the second copy");
                    site.check(vessels(helper).freeBody(twins.key, ZONE), "it was not freed");
                    site.same(List.of(), held(twins.copy), "what holds the second copy once it is freed");
                    twins.hide();
                }))
                .thenIdle(12)
                .thenExecute(site.step(twins::show))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    own.run();
                    site.same(List.of(), held(twins.copy), "what holds the second copy once it is back");
                    vessels(helper).remove(twins.vessel);
                    site.check(twins.copy.isAlive() && !twins.copy.isRemoved(), "the copy went with the vessel");
                    listed(site, twins.key, ZONE, Optional.empty(), true, "the second copy, once the vessel is removed");
                })));
    }

    /**
     * L'engin d'un véhicule retiré s'en va avec lui, mais pas le second exemplaire, que rien n'y rattache plus une fois oublié :
     * il revient avec sa cargaison, et se note de nouveau.
     */
    @GameTest(template = "empty", batch = "left_twin_forgotten", timeoutTicks = 2400)
    public static void aForgottenCopyOfARemovedVesselIsNotErased(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Twins twins = new Twins(helper, "left_twin_forgotten", 135);
        Site site = twins.site;
        twins.finish(twins.start()
                .thenExecute(site.step(twins::show))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    site.check(vessels(helper).freeBody(twins.key, ZONE), "it was not freed");
                    vessels(helper).remove(twins.vessel);
                    twins.hide();
                }))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    site.check(vessels(helper).forgetBody(twins.key, ZONE), "it was not forgotten");
                    twins.show();
                }))
                .thenIdle(25)
                .thenExecute(site.step(() -> twins.kept("once it is back"))));
    }

    /** De même s'il se montre pour la première fois après le retrait. L'engin du véhicule, lui, s'en va à son retour. */
    @GameTest(template = "empty", batch = "left_twin_late", timeoutTicks = 2400)
    public static void aCopyFirstSeenOnceItsVesselIsRemovedIsNotErased(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Twins twins = new Twins(helper, "left_twin_late", 136);
        Site site = twins.site;
        twins.finish(twins.unloaded(twins.start())
                .thenExecute(site.step(() -> {
                    vessels(helper).remove(twins.vessel);
                    SpaceServer.get().restartVessels();
                    twins.show();
                }))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    twins.kept("when it shows up");
                    twins.ground.force();
                }))
                .thenWaitUntil(twins.ground::loaded)
                .thenIdle(60)
                .thenExecute(site.step(() -> {
                    site.check(twins.ground.level.getEntity(twins.key) == null, "the craft of the removed vessel stayed");
                    twins.kept("once the craft of the vessel is removed");
                })));
    }

    /**
     * Réparé puis libéré dans le même lot, l'engin est déjà celui de son véhicule, qui dérive dans la zone de vol : ce qui l'y
     * tient n'est pas au moteur de le lever parce qu'on l'a libéré.
     */
    @GameTest(template = "empty", batch = "left_twin_adrift", timeoutTicks = 2400)
    public static void aCraftItsVesselTookBackInTheSameBatchStaysHeldOnItsWay(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Twins twins = new Twins(helper, "left_twin_adrift", 140);
        Site site = twins.site;
        twins.finish(twins.unloaded(twins.start().thenExecute(site.step(() -> vessels(helper).wreck(twins.vessel))))
                .thenExecute(site.step(() -> {
                    twins.show();
                    SpaceServer.get().restartVessels();
                }))
                .thenIdle(25)
                .thenExecute(site.step(() -> {
                    site.batch(() -> {
                        vessels(helper).repair(twins.vessel);
                        site.check(vessels(helper).freeBody(twins.key, ZONE), "it was not freed");
                    });
                    site.same(Optional.of(ZONE), vessels(helper).bodyOf(twins.vessel).map(body -> body.location().dimension()),
                            "where its body is once it is repaired");
                    site.same(List.of("eriniumspace:passage"), held(twins.copy), "what holds the craft of a vessel adrift");
                })));
    }

    // Ce qui touche à la réparation

    /** Redite après la réparation, la destruction de l'ancien corps ne perd pas de nouveau le véhicule. */
    @GameTest(template = "empty", batch = "left_destroyed_twice", timeoutTicks = 1200)
    public static void aDestructionToldAgainDoesNotUndoTheRepair(GameTestHelper helper) {
        Site site = new Site(helper, "left_destroyed_twice");
        AxionBodyGameTests.Site ground = ground(site, 129);
        BlockPos place = BlockPos.containing(ground.at(0).position().x(), ground.at(0).position().y(), ground.at(0).position().z());
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    ground.floor();
                    ground.id = ground.vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME)).create().id();
                    TestDrone.GIVEN.put(ground.id, TestDrone.keyed(ground.at(0)));
                    ground.vessels.land(ground.id, HOME, Surface.MAIN, ground.at(0));
                    ground.unforce();
                }))
                .thenWaitUntil(() -> helper.assertTrue(!ground.level.isPositionEntityTicking(place), "its chunk is still active"))
                .thenExecute(site.step(() -> {
                    UUID key = TestDrone.CRAFTS.get(ground.id).key;
                    site.check(ground.vessels.bodyDestroyed(ground.id, key) && ground.vessel().wrecked(), "not a wreck");
                    ground.vessels.repair(ground.id);
                    site.check(!ground.vessel().wrecked() && ground.vessels.bodyOf(ground.id).isEmpty(), "not repaired, or too early");
                    site.check(!ground.vessels.bodyDestroyed(ground.id, key), "the body it no longer has was said to be its own");
                    site.check(!ground.vessel().wrecked(), "a wreck again: its repair is lost");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Posé dans un monde qui n'existe plus, un véhicule réparé n'a nulle part où recevoir un corps : posé ailleurs, il l'a. */
    @GameTest(template = "empty", batch = "left_world_gone", timeoutTicks = 800)
    public static void aVesselLandedInAWorldThatIsGoneGetsItsBodyWhereItIsLandedNext(GameTestHelper helper) {
        Site site = new Site(helper, "left_world_gone");
        AxionBodyGameTests.Site ground = ground(site, 130);
        Id nowhere = new Id(EriniumSpace.ID, "nobody_declares_it");
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> ground.land(TestDrone.KEPT)))
                .thenIdle(12)
                .thenExecute(site.step(() -> {
                    id[0] = ground.id;
                    ground.id = null;
                    site.left.add(() -> {
                        vessels(helper).remove(id[0]);
                        vessels(helper).leftBodies().stream().filter(body -> body.at().dimension().equals(nowhere))
                                .forEach(body -> vessels(helper).forgetBody(body.key(), nowhere));
                    });
                    TestDrone.CRAFTS.get(id[0]).release();
                    vessels(helper).wreck(id[0]);
                    Fleets.rewrite(id[0], vessel -> {
                        WorldPos there = new WorldPos(nowhere, vessel.embodiment().at().position(), Quat.IDENTITY);
                        return vessel.withState(new VesselState.Landed(HOME, Surface.MAIN, there))
                                .withBody(new Embodiment(vessel.embodiment().provider(), UUID.randomUUID(), there, true));
                    });
                    vessels(helper).repair(id[0]);
                }))
                .thenIdle(140)
                .thenExecute(site.step(() -> {
                    site.check(vessels(helper).bodyOf(id[0]).isEmpty(), "a body in a world that does not exist");
                    site.check(!vessels(helper).get(id[0]).orElseThrow().wrecked(), "still a wreck");
                    vessels(helper).land(id[0], HOME, Surface.MAIN, ground.at(0));
                    site.same(Optional.of(OVERWORLD), vessels(helper).bodyOf(id[0]).map(body -> body.location().dimension()),
                            "where its body is once it is landed elsewhere");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** Retirer un véhicule sain n'emporte pas l'engin chargé qu'un mod a donné à un autre. */
    @GameTest(template = "empty", batch = "left_shared", timeoutTicks = 400)
    public static void aCraftAnotherVesselHasStaysWhenTheFirstIsRemoved(GameTestHelper helper) {
        Site site = new Site(helper, "left_shared");
        AxionBodyGameTests.Site ground = ground(site, 131);
        helper.startSequence()
                .thenWaitUntil(ground::loaded)
                .thenExecute(site.step(() -> {
                    ground.floor();
                    for (boolean keyed : new boolean[] {true, false}) {
                        String what = keyed ? "a body with a key" : "a body without one";
                        TestDrone body = TestDrone.keyed(ground.at(0));
                        body.key = keyed ? body.key : null;
                        List<UUID> both = Stream.generate(() -> ground.vessels.request(TestDrone.KEPT).at(Destination.orbit(HOME))
                                .create().id()).limit(2).toList();
                        both.forEach(id -> {
                            site.left.add(() -> ground.vessels.remove(id));
                            TestDrone.GIVEN.put(id, body);
                            ground.vessels.land(id, HOME, Surface.MAIN, ground.at(0));
                        });
                        ground.vessels.remove(both.get(0));
                        site.check(body.valid(), what + " was removed, and another vessel has it");
                        site.check(!TestDeclarations.REMOVED.contains(both.get(0)), what + ": its provider was told to remove it");
                        site.same(Optional.<VesselBody>of(body), ground.vessels.bodyOf(both.get(1)), what + ", the body of the other");
                        ground.vessels.remove(both.get(1));
                        site.check(!body.valid(), what + " stayed once nobody has it");
                    }
                }))
                .thenExecute(site::close).thenSucceed();
    }
}
