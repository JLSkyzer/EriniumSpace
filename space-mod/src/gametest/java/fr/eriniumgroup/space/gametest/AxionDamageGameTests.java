package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.damage.ComponentBrokenEvent;
import fr.eriniumgroup.space.api.damage.DamageRequest;
import fr.eriniumgroup.space.api.damage.Integrity;
import fr.eriniumgroup.space.api.damage.IntegrityLayout;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.vessels.BodyHit;
import fr.eriniumgroup.space.api.vessels.BodyImpact;
import fr.eriniumgroup.space.api.vessels.BodyPart;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.config.PartLink;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les composants d'un véhicule qui sont des pièces de son corps. Les uns avec un engin d'AxionEngine, dont la coque vaut cent
 * points de vie et le capot quarante ; les autres avec le corps d'un mod, qui se comporte pareil et joue aussi sans AxionEngine.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AxionDamageGameTests {
    private static final Id BLAST = new Id(EriniumSpace.ID, "test_blast");
    private static final Id KIND = new Id(EriniumSpace.ID, "test_meteor");
    private static final Id STRAIGHT = new Id(EriniumSpace.ID, "test_straight");
    /** Les joules d'un point de vie, tels qu'AxionEngine les règle d'office. */
    private static final double JOULES = 5000;

    private AxionDamageGameTests() {
    }

    /** Une coque et un capot reliés aux pièces, et un radar qui ne l'est pas. */
    private static IntegrityLayout layout() {
        return IntegrityLayout.builder().component("hull", 200).vital().axionPart("coque")
                .component("bonnet", 50).axionPart("capot").component("radar", 20).build();
    }

    /** Un véhicule posé sur son sol, avec son corps. */
    private static final class Bench {
        final GameTestHelper helper;
        final AxionBodyGameTests.Site site;
        final SpaceService space;
        private final List<Runnable> left = new ArrayList<>();
        final List<String> broken = new ArrayList<>();
        Ref ref;
        Meteor meteor;

        Bench(GameTestHelper helper, int number) {
            this.helper = helper;
            this.site = new AxionBodyGameTests.Site(helper, number);
            this.space = SpaceApi.require(helper.getLevel().getServer());
            space.meteors().clear();
            Consumer<ComponentBrokenEvent> listener = event -> {
                if (event.request().target().equals(ref)) {
                    broken.add(event.component() + " " + event.request().kind().path());
                }
            };
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ComponentBrokenEvent.class, listener);
            left.add(() -> MinecraftForge.EVENT_BUS.unregister(listener));
        }

        void land(Id type, IntegrityLayout layout) {
            site.land(type);
            ref = Ref.vessel(site.id);
            IntegrityGameTests.dress(space, ref, layout);
            left.add(() -> IntegrityGameTests.dress(space, ref, null));
        }

        /** AxionEngine ne simule pas un engin loin de tout joueur (R-612) : il en faut un à côté. */
        void witness() {
            Vec3d near = site.at(0).position();
            ServerPlayer player = TestPlayers.connected(helper);
            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.teleportTo(site.level, near.x(), near.y() + 4, near.z() + 8, 180, 0);
            left.add(() -> helper.getLevel().getServer().getPlayerList().remove(player));
        }

        PilotableBody body() {
            return site.body();
        }

        TestDrone drone() {
            return TestDrone.CRAFTS.get(site.id);
        }

        double health(String part) {
            return body().parts().stream().filter(each -> each.name().equals(part)).mapToDouble(BodyPart::health)
                    .findFirst().orElse(Double.NaN);
        }

        double points(String component) {
            return space.integrity().of(ref).flatMap(now -> now.component(component)).map(Integrity.Component::points)
                    .orElse(Double.NaN);
        }

        void hit(double points, String component) {
            space.integrity().damage(DamageRequest.builder(ref, BLAST).points(points).component(component).build());
        }

        void near(double expected, double found, double by, String what) {
            helper.assertTrue(Math.abs(expected - found) <= by, what + ": " + found + " instead of " + expected);
        }

        /** Chaque composant relié a la part de points que sa pièce a de santé. */
        void same(String when) {
            near(health("coque"), points("hull") / 200, 1e-4, when + ", the hull against its part");
            near(health("capot"), points("bonnet") / 50, 1e-4, when + ", the bonnet against its part");
        }

        /** Un choc donné au corps par un autre que nous. */
        void strike(double joules) {
            Vec3d at = body().location().position();
            helper.assertTrue(body().impact(new BodyImpact(at.plus(new Vec3d(0, 0.5, 1.2)), new Vec3d(0, 0, 1), joules, 0.01, 50,
                    Set.of(BodyImpact.Kind.BLUNT), Optional.empty())), "the body takes no impact");
        }

        void meteor(double mass, double speed) {
            Vec3d at = body().location().position();
            meteor = space.meteors().spawn(site.level, MeteorSpec.builder(KIND, at.plus(new Vec3d(-10, 0.5, 0)),
                    new Vec3d(speed, 0, 0), mass, 0.3).trajectory(STRAIGHT).crater(MeteorSpec.NO_CRATER).build());
        }

        void landed() {
            helper.assertTrue(meteor.state() == Meteor.State.IMPACTED, "the meteor is " + meteor.state());
        }

        void close() {
            for (int i = left.size() - 1; i >= 0; i--) {
                left.get(i).run();
            }
            left.clear();
            space.meteors().clear();
            site.close();
            TestDrone.CRAFTS.remove(site.id);
            Settings.reset();
        }

        /** Une étape jouée une fois : tombée, elle rend tout. */
        Runnable step(Runnable work) {
            return () -> {
                try {
                    work.run();
                } catch (GameTestAssertException e) {
                    close();
                    throw e;
                } catch (RuntimeException e) {
                    EriniumSpace.LOGGER.error("damage test step failed", e);
                    close();
                    throw new GameTestAssertException(e.toString());
                }
            };
        }

        /** Une attente : un essai déjà tombé attend encore, et n'arrête pas le serveur parce que son engin n'est plus là. */
        Runnable until(Runnable check) {
            return () -> {
                try {
                    check.run();
                } catch (GameTestAssertException e) {
                    throw e;
                } catch (RuntimeException e) {
                    throw new GameTestAssertException(e.toString());
                }
            };
        }
    }

    /** Un engin d'AxionEngine à pièces, posé et immobile. */
    private static GameTestSequence engine(GameTestHelper helper, Bench bench, Id type, IntegrityLayout layout) {
        return helper.startSequence()
                .thenWaitUntil(bench.site::loaded)
                .thenExecute(bench.step(() -> {
                    bench.land(type, layout);
                    bench.witness();
                }))
                .thenWaitUntil(bench.site::embodied)
                .thenIdle(40);
    }

    /** Le corps d'un mod, aux mêmes pièces. */
    private static GameTestSequence drone(GameTestHelper helper, Bench bench, IntegrityLayout layout) {
        return helper.startSequence()
                .thenWaitUntil(bench.site::loaded)
                .thenExecute(bench.step(() -> bench.land(TestDrone.TYPE, layout)))
                .thenWaitUntil(() -> helper.assertTrue(bench.site.vessels.bodyOf(bench.site.id).isPresent(), "no body yet"))
                .thenExecute(bench.step(() -> {
                    bench.drone().health.put("coque", 1f);
                    bench.drone().health.put("capot", 1f);
                    bench.drone().target = "coque";
                }))
                .thenIdle(2);
    }

    // AxionEngine

    /** Un choc ôte à une pièce ce que son énergie vaut, on la repose où l'on veut, et un rayon la nomme. */
    @GameTest(template = "empty", batch = "axionDamageImpact", timeoutTicks = 900)
    public static void anImpactHurtsAPart(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Bench bench = new Bench(helper, 120);
        engine(helper, bench, TestDeclarations.PARTS, null)
                .thenExecute(bench.step(() -> {
                    helper.assertTrue(bench.body().parts().stream().map(BodyPart::name).toList()
                            .equals(List.of("coque", "capot")), "parts " + bench.body().parts());
                    // Posé sur le sol, il peut s'y être à peine marqué.
                    helper.assertTrue(bench.health("coque") > 0.99 && bench.health("capot") > 0.99, "parts "
                            + bench.body().parts());
                    Vec3d at = bench.body().location().position();
                    BodyHit hit = bench.body().raycast(at.plus(new Vec3d(0, 0.5, 6)), at.plus(new Vec3d(0, 0.5, -6)))
                            .orElseThrow(() -> new GameTestAssertException("the ray went through"));
                    helper.assertTrue(!hit.approximate() && hit.part().isPresent(), "the ray says " + hit);
                    helper.assertTrue(hit.normal().z() > 0.5, "the surface looks towards " + hit.normal());
                    helper.assertTrue(bench.body().raycast(at.plus(new Vec3d(0, 9, 6)), at.plus(new Vec3d(0, 9, -6))).isEmpty(),
                            "a ray above met it");
                    bench.strike(20 * JOULES);
                }))
                .thenWaitUntil(bench.until(() -> helper.assertTrue(bench.health("coque") + bench.health("capot") < 1.95,
                        "nothing was hurt: " + bench.body().parts())))
                .thenIdle(3)
                .thenExecute(bench.step(() -> {
                    EriniumSpace.LOGGER.info("[damage] 20 health points of energy on a part: {}", bench.body().parts());
                    helper.assertTrue(bench.body().setPart("coque", 0.5), "no such part");
                    helper.assertTrue(!bench.body().setPart("aile", 0.5), "a part that does not exist");
                }))
                .thenWaitUntil(bench.until(() -> bench.near(0.5, bench.health("coque"), 1e-4, "the part once set")))
                .thenExecute(bench.step(bench::close))
                .thenSucceed();
    }

    /** Ce que l'engin perd de lui-même est ôté au composant ; ce que le moteur ôte ou rend est posé sur la pièce. */
    @GameTest(template = "empty", batch = "axionDamageFollows", timeoutTicks = 1200)
    public static void aLinkedComponentFollowsItsPart(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Bench bench = new Bench(helper, 121);
        engine(helper, bench, TestDeclarations.PARTS, layout())
                .thenExecute(bench.step(() -> bench.strike(20 * JOULES)))
                .thenIdle(25)
                .thenExecute(bench.step(() -> {
                    helper.assertTrue(bench.points("hull") + bench.points("bonnet") < 249, "nothing was lost: "
                            + bench.space.integrity().of(bench.ref));
                    bench.same("after an impact");
                    bench.near(20, bench.points("radar"), 0, "what no part stands for");
                    bench.hit(bench.points("hull") - 80, "hull");
                    bench.near(80, bench.points("hull"), 1e-6, "the hull at once");
                }))
                .thenIdle(5)
                .thenExecute(bench.step(() -> {
                    bench.near(0.4, bench.health("coque"), 1e-4, "the part after our hit");
                    bench.space.integrity().repair(bench.ref, "hull", 1000);
                }))
                .thenIdle(5)
                .thenExecute(bench.step(() -> {
                    bench.near(1, bench.health("coque"), 1e-4, "the part once repaired");
                    bench.near(200, bench.points("hull"), 1e-6, "the hull once repaired");
                    helper.assertTrue(bench.body().setPart("capot", 0), "no bonnet");
                }))
                .thenIdle(25)
                .thenExecute(bench.step(() -> {
                    helper.assertTrue(bench.broken.equals(List.of("bonnet parts")), "broken: " + bench.broken);
                    bench.near(0, bench.points("bonnet"), 0, "the bonnet once its part is gone");
                    bench.close();
                }))
                .thenSucceed();
    }

    /** Une météorite frappe l'engin : il perd ce que sa pièce perd, et rien de plus. */
    @GameTest(template = "empty", batch = "axionDamageOnce", timeoutTicks = 1200)
    public static void aHitIsNotCountedTwice(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Bench bench = new Bench(helper, 122);
        engine(helper, bench, TestDeclarations.PARTS, layout())
                // Un point par kilojoule : le moteur, s'il comptait aussi, ôterait cent points de plus.
                .thenExecute(bench.step(() -> {
                    Settings.hold(SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE, 1000);
                    bench.meteor(500, 20);
                }))
                .thenWaitUntil(bench.until(bench::landed))
                .thenIdle(25)
                .thenExecute(bench.step(() -> {
                    double parts = (1 - bench.health("coque")) * 200 + (1 - bench.health("capot")) * 50;
                    double lost = 250 - bench.points("hull") - bench.points("bonnet");
                    EriniumSpace.LOGGER.info("[damage] a meteor of 100 kJ: parts {}, {} points lost", bench.body().parts(), lost);
                    helper.assertTrue(parts > 1, "the meteor did not hurt the craft: " + bench.body().parts());
                    bench.near(parts, lost, parts * 0.01, "points lost");
                    bench.near(20, bench.points("radar"), 0, "the radar, while the part it touched is known");
                    bench.close();
                }))
                .thenSucceed();
    }

    /** L'engin sort dans l'espace : la même santé à l'arrivée, et les mêmes points. */
    @GameTest(template = "empty", batch = "axionDamageWorlds", timeoutTicks = 1200)
    public static void healthCrossesAWorldChange(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        PassageGameTests.Trip trip = new PassageGameTests.Trip(helper, 103);
        Ref[] ref = new Ref[1];
        helper.startSequence()
                .thenWaitUntil(trip::loaded)
                .thenExecute(() -> {
                    trip.land(TestDeclarations.PARTS);
                    ref[0] = Ref.vessel(trip.id);
                    IntegrityGameTests.dress(trip.space, ref[0], layout());
                })
                .thenWaitUntil(trip.site::embodied)
                .thenIdle(5)
                .thenExecute(() -> {
                    trip.pilot(GameType.CREATIVE);
                    trip.space.integrity().damage(DamageRequest.builder(ref[0], BLAST).points(120).component("hull").build());
                    trip.space.integrity().damage(DamageRequest.builder(ref[0], BLAST).points(10).component("bonnet").build());
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(health(trip, "coque", 0.4) && health(trip, "capot", 0.8), "before: "
                            + trip.body().parts());
                    trip.climbOut();
                })
                .thenWaitUntil(trip::expectFlying)
                .thenIdle(40)
                .thenWaitUntil(trip::oneCopy)
                .thenExecute(() -> {
                    helper.assertTrue(health(trip, "coque", 0.4) && health(trip, "capot", 0.8), "after: "
                            + trip.body().parts());
                    Integrity now = trip.space.integrity().of(ref[0]).orElseThrow();
                    helper.assertTrue(Math.abs(now.component("hull").orElseThrow().points() - 80) < 0.8
                            && Math.abs(now.component("bonnet").orElseThrow().points() - 40) < 0.4, "points " + now);
                    IntegrityGameTests.dress(trip.space, ref[0], null);
                    trip.close();
                })
                .thenSucceed();
    }

    private static boolean health(PassageGameTests.Trip trip, String part, double expected) {
        return trip.body().parts().stream().anyMatch(each -> each.name().equals(part)
                && Math.abs(each.health() - expected) < 0.01 * expected);
    }

    /** Un engin dont la definition n'a pas de pièces : les composants qui en nomment une gardent leurs points à eux. */
    @GameTest(template = "empty", batch = "axionDamageNone", timeoutTicks = 1200)
    public static void aDefinitionWithoutDamageUsesOurPoints(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Bench bench = new Bench(helper, 124);
        engine(helper, bench, TestDeclarations.TWO_SEATS, layout())
                .thenExecute(bench.step(() -> {
                    helper.assertTrue(bench.body().parts().isEmpty(), "parts " + bench.body().parts());
                    bench.hit(30, "hull");
                    bench.near(170, bench.points("hull"), 1e-6, "after a hit");
                    Settings.hold(SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE, 200);
                    bench.meteor(500, 20);
                }))
                .thenWaitUntil(bench.until(bench::landed))
                .thenExecute(bench.step(() -> {
                    // Vingt points, à la vitesse que l'engin a prise près.
                    bench.near(220, bench.points("hull") + bench.points("bonnet") + bench.points("radar"), 1,
                            "after a meteor of 100 kJ");
                    bench.close();
                }))
                .thenSucceed();
    }

    /** Un corps qui n'a pas de pièces, avec ou sans AxionEngine : nos points, et eux seuls. */
    @GameTest(template = "empty", batch = "axionDamageWithout", timeoutTicks = 900)
    public static void withoutAxionEngineOurPointsRemain(GameTestHelper helper) {
        Bench bench = new Bench(helper, 125);
        drone(helper, bench, layout())
                .thenExecute(bench.step(() -> {
                    bench.drone().health.clear();
                    bench.hit(30, "hull");
                    Settings.hold(SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE, 200);
                    bench.meteor(500, 20);
                }))
                .thenWaitUntil(bench.until(bench::landed))
                .thenExecute(bench.step(() -> {
                    bench.near(220, bench.points("hull") + bench.points("bonnet") + bench.points("radar"), 1e-6,
                            "after a hit of 30 and a meteor of 100 kJ");
                    helper.assertTrue(bench.drone().impacts.isEmpty(), "it was given an impact");
                    bench.close();
                }))
                .thenSucceed();
    }

    // Le corps d'un mod

    /** Les autres composants perdent leurs points, le corps reçoit le reste, et rien n'est compté deux fois. */
    @GameTest(template = "empty", batch = "axionDamageShared", timeoutTicks = 900)
    public static void whatIsNotAPartTakesItsShareFirst(GameTestHelper helper) {
        Bench bench = new Bench(helper, 126);
        IntegrityLayout shielded = layout().toBuilder().component("shield", 15).absorbsFirst().build();
        drone(helper, bench, shielded)
                .thenExecute(bench.step(() -> {
                    Settings.hold(SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE, 400);
                    bench.meteor(500, 20);
                }))
                .thenWaitUntil(bench.until(bench::landed))
                .thenExecute(bench.step(() -> {
                    helper.assertTrue(bench.drone().impacts.size() == 1, bench.drone().impacts.size() + " impacts");
                    bench.near(0, bench.points("shield"), 1e-9, "the shield");
                    double radar = 20 - bench.points("radar");
                    double given = bench.drone().impacts.get(0).joules();
                    bench.near(1e5 * (40 - 15 - radar) / 40, given, 1e-3, "joules given, the radar having lost " + radar);
                }))
                .thenIdle(12)
                .thenExecute(bench.step(() -> {
                    double lost = bench.drone().impacts.get(0).joules() / TestDrone.TOUGH;
                    bench.near(1 - lost, bench.health("coque"), 1e-6, "the part");
                    bench.near(200 * (1 - lost), bench.points("hull"), 1e-3, "the hull");
                    bench.near(50, bench.points("bonnet"), 0, "the bonnet, whose part was not touched");
                    bench.close();
                }))
                .thenSucceed();
    }

    /** À zéro, les pièces ne sont relues qu'à la demande et quand le corps s'en va ; sinon, toutes les {@code sampleTicks}. */
    @GameTest(template = "empty", batch = "axionDamageSample", timeoutTicks = 900)
    public static void thePartsAreReadAtThePaceOfTheSetting(GameTestHelper helper) {
        Bench bench = new Bench(helper, 127);
        drone(helper, bench, layout())
                .thenExecute(bench.step(() -> {
                    bench.near(200, bench.points("hull"), 0, "the hull at first");
                    Settings.hold(SpaceConfig.DAMAGE_AXION_SAMPLE_TICKS, 0);
                    bench.drone().health.put("capot", 0f);
                }))
                .thenIdle(60)
                .thenExecute(bench.step(() -> {
                    helper.assertTrue(bench.broken.isEmpty(), "read though nothing asked: " + bench.broken);
                    bench.near(0, bench.points("bonnet"), 0, "the bonnet once asked for");
                }))
                .thenIdle(2)
                .thenExecute(bench.step(() -> {
                    helper.assertTrue(bench.broken.equals(List.of("bonnet parts")), "broken: " + bench.broken);
                    Settings.hold(SpaceConfig.DAMAGE_AXION_SAMPLE_TICKS, 10);
                    bench.space.integrity().repair(bench.ref, "bonnet", 50);
                    bench.broken.clear();
                }))
                .thenIdle(4)
                .thenExecute(bench.step(() -> {
                    bench.near(1, bench.health("capot"), 0, "the part once repaired");
                    bench.drone().health.put("capot", 0f);
                }))
                .thenIdle(12)
                .thenExecute(bench.step(() -> {
                    helper.assertTrue(bench.broken.equals(List.of("bonnet parts")), "not read within ten ticks: " + bench.broken);
                    bench.close();
                }))
                .thenSucceed();
    }

    /** Un corps qui s'en va laisse ce que ses pièces avaient perdu, même si personne ne les lisait ; le suivant le reçoit. */
    @GameTest(template = "empty", batch = "axionDamageNewBody", timeoutTicks = 900)
    public static void aNewBodyGetsTheHealthOfTheOldOne(GameTestHelper helper) {
        Bench bench = new Bench(helper, 128);
        TestDrone[] first = new TestDrone[1];
        drone(helper, bench, layout())
                .thenExecute(bench.step(() -> {
                    bench.near(200, bench.points("hull"), 0, "the hull at first");
                    Settings.hold(SpaceConfig.DAMAGE_AXION_SAMPLE_TICKS, 0);
                    first[0] = bench.drone();
                    first[0].health.put("coque", 0.25f);
                    first[0].release();
                }))
                .thenWaitUntil(bench.until(() -> helper.assertTrue(bench.drone() != first[0]
                        && bench.site.vessels.bodyOf(bench.site.id).isPresent(), "no new body yet")))
                .thenExecute(bench.step(() -> {
                    bench.drone().health.put("coque", 1f);
                    bench.drone().health.put("capot", 1f);
                    Settings.hold(SpaceConfig.DAMAGE_AXION_SAMPLE_TICKS, 10);
                }))
                .thenIdle(14)
                .thenExecute(bench.step(() -> {
                    bench.near(50, bench.points("hull"), 1e-3, "the hull");
                    bench.near(0.25, bench.health("coque"), 1e-6, "the part of the new body");
                    bench.near(1, bench.health("capot"), 0, "the part nothing had hurt");
                    helper.assertTrue(bench.drone().sets == 1, bench.drone().sets + " parts were set");
                    bench.close();
                }))
                .thenSucceed();
    }

    /** Un lot abandonné : les points reviennent, la pièce n'a rien reçu, et ce qu'elle perd ensuite compte une fois. */
    @GameTest(template = "empty", batch = "axionDamageBatch", timeoutTicks = 900)
    public static void aGivenUpBatchLeavesThePartsAlone(GameTestHelper helper) {
        Bench bench = new Bench(helper, 129);
        drone(helper, bench, layout())
                .thenExecute(bench.step(() -> {
                    Settings.hold(SpaceConfig.DAMAGE_AXION_SAMPLE_TICKS, 0);
                    bench.near(200, bench.points("hull"), 0, "the hull at first");
                    bench.drone().health.put("coque", 0.5f);
                }))
                .thenIdle(1)
                .thenExecute(bench.step(() -> {
                    try {
                        bench.space.storage().batch(Durability.DEFERRED, batch -> {
                            bench.near(100, bench.points("hull"), 1e-3, "read inside the batch");
                            bench.hit(40, "hull");
                            throw new IllegalStateException("given up");
                        });
                    } catch (IllegalStateException expected) {
                        helper.assertTrue("given up".equals(expected.getMessage()), "why: " + expected);
                    }
                    helper.assertTrue(bench.drone().sets == 0, "the part was set");
                }))
                .thenIdle(2)
                .thenExecute(bench.step(() -> {
                    bench.near(100, bench.points("hull"), 1e-3, "the loss of the part, read again");
                    bench.near(0.5, bench.health("coque"), 0, "the part");
                    bench.close();
                }))
                .thenSucceed();
    }

    /** Coupé, le lien n'existe plus : la pièce et le composant vont chacun leur chemin, et une météorite n'ôte que nos points. */
    @GameTest(template = "empty", batch = "axionDamageOff", timeoutTicks = 900)
    public static void theLinkCanBeTurnedOff(GameTestHelper helper) {
        Bench bench = new Bench(helper, 130);
        drone(helper, bench, layout())
                .thenExecute(bench.step(() -> {
                    Settings.hold(SpaceConfig.DAMAGE_AXION_LINK, PartLink.OFF);
                    Settings.hold(SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE, 200);
                    bench.drone().health.put("coque", 0.5f);
                    bench.meteor(500, 20);
                }))
                .thenWaitUntil(bench.until(bench::landed))
                .thenIdle(12)
                .thenExecute(bench.step(() -> {
                    bench.near(250, bench.points("hull") + bench.points("bonnet") + bench.points("radar"), 1e-6,
                            "after a meteor of 100 kJ");
                    helper.assertTrue(bench.drone().impacts.isEmpty() && bench.drone().sets == 0, "the body was touched");
                    bench.close();
                }))
                .thenSucceed();
    }

    /** Un véhicule à qui aucun mod ne donne de points : une météorite abîme quand même son corps. */
    @GameTest(template = "empty", batch = "axionDamageBare", timeoutTicks = 900)
    public static void aVesselWithoutPointsIsStillDented(GameTestHelper helper) {
        Bench bench = new Bench(helper, 131);
        drone(helper, bench, null)
                .thenExecute(bench.step(() -> bench.meteor(500, 20)))
                .thenWaitUntil(bench.until(bench::landed))
                .thenIdle(2)
                .thenExecute(bench.step(() -> {
                    bench.near(0.9, bench.health("coque"), 1e-6, "the part after 100 kJ");
                    Settings.hold(SpaceConfig.DAMAGE_ENABLED, false);
                    bench.meteor(500, 20);
                }))
                .thenWaitUntil(bench.until(bench::landed))
                .thenIdle(2)
                .thenExecute(bench.step(() -> {
                    bench.near(0.9, bench.health("coque"), 1e-6, "the part with damage.enabled off");
                    bench.close();
                }))
                .thenSucceed();
    }
}
