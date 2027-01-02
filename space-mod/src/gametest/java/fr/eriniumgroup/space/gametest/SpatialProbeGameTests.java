package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.Contact;
import dev.axion.api.assembly.ContactListener;
import dev.axion.api.content.DefinitionRef;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.DistanceScale;
import dev.axion.api.physics.MassProperties;
import dev.axion.api.physics.PhysicsService;
import dev.axion.api.physics.RayHit;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorEntityHitEvent;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.meteors.MeteorVehicleHitEvent;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Ce que le lot 5 suppose d'AxionEngine, de Minecraft et de nos météorites, essayé avant d'en dépendre : les chocs
 * d'engins, les rayons, un engin rapide devant une météorite, la mort dans un monde de vol. Des sondes : elles écrivent ce
 * qui arrive (lignes {@code [spatial-probe] …} du journal) et n'exigent que d'avoir vraiment eu lieu. Jouées seulement avec
 * {@code -Pmeasure=<n'importe quoi>}, à refaire à chaque changement d'épingle.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SpatialProbeGameTests {
    private static final ResourceKey<Level> FLIGHT = ResourceKey.create(Registries.DIMENSION,
            new ResourceLocation(EriniumSpace.ID, "test_flight"));
    private static final String CAUSE = "eriniumspace:probe";
    private static final String DRIVER = "conducteur";
    /** Une voiture sur ses roues, une caisse, et la même voiture sans roues : une coque rigide. */
    private static final DefinitionRef BUGGY = axion("example/buggy");
    private static final DefinitionRef CRATE = axion("example/crate");
    private static final DefinitionRef HULL = new DefinitionRef(new ResourceLocation(EriniumSpace.ID, "two_seats"));
    private static final DimensionEnvironment WEIGHTLESS = new DimensionEnvironment(DimensionEnvironment.Vector.ZERO,
            DimensionEnvironment.Vector.ZERO, new DimensionEnvironment.Air(0, 63, 8500, 288.15));

    private SpatialProbeGameTests() {
    }

    private static DefinitionRef axion(String path) {
        return new DefinitionRef(new ResourceLocation("axion", path));
    }

    /** L'écouteur de chocs de ces sondes, enregistré par {@link TestDeclarations#content} : muet tant qu'aucune ne l'arme. */
    static ContactListener contacts() {
        return Contacts.INSTANCE;
    }

    // P2 : les chocs de deux engins, le bruit d'un engin posé

    @GameTest(template = "empty", batch = "spatialProbeContact", timeoutTicks = 6000)
    public static void probeContactListener(GameTestHelper helper) {
        crashes(helper, 210_000, List.of(
                new Case("crate at 5 m/s", CRATE, 5, 8, null),
                new Case("crate at 50 m/s", CRATE, 50, 20, null),
                new Case("buggy at 5 m/s", BUGGY, 5, 8, null),
                new Case("buggy at 50 m/s", BUGGY, 50, 20, null)));
    }

    @GameTest(template = "empty", batch = "spatialProbeRest", timeoutTicks = 6000)
    public static void probeContactsOfACraftAtRest(GameTestHelper helper) {
        if (idle(helper)) {
            return;
        }
        List<DefinitionRef> definitions = List.of(CRATE, HULL, BUGGY);
        GameTestSequence sequence = helper.startSequence();
        for (int i = 0; i < definitions.size(); i++) {
            Rest rest = new Rest(helper, definitions.get(i), new Vec3(230_008.5 + i * 2000, 101.5, 8.5));
            sequence.thenExecute(guard(rest::begin)).thenWaitUntil(rest.bench::loaded).thenExecute(guard(rest::drop))
                    .thenIdle(200).thenExecute(guard(rest::landed))
                    .thenIdle(200).thenExecute(guard(() -> rest.report("left alone")))
                    .thenExecuteFor(200, guard(rest::nudge)).thenExecute(guard(rest::end)).thenIdle(5);
        }
        sequence.thenSucceed();
    }

    // P3 : le même choc sous une échelle des distances

    /**
     * L'échelle retombe à 1 à moins de {@code near} blocs d'une autre chose. Avec les distances des zones de vol des essais
     * (2 000 et 4 000), deux engins qui se touchent sont donc toujours à l'échelle 1 ; avec une bande d'un demi-bloc,
     * l'échelle 20 vaut presque jusqu'au contact. À 250 m/s un tick fait plus de 12 m : l'échelle vaut encore 20 au tick
     * d'avant le choc, et la vitesse réelle ne se confond plus avec les blocs parcourus.
     */
    @GameTest(template = "empty", batch = "spatialProbeScale", timeoutTicks = 12_000)
    public static void probeContactUnderDistanceScale(GameTestHelper helper) {
        DistanceScale close = new DistanceScale(20, DistanceScale.Axes.ALL, 0, 0.5);
        DistanceScale zone = new DistanceScale(20, DistanceScale.Axes.ALL, 2000, 4000);
        crashes(helper, 250_000, List.of(
                new Case("crate at 50 m/s, scale 1", CRATE, 50, 20, null),
                new Case("crate at 50 m/s, scale 20 up to half a block", CRATE, 50, 20, close),
                new Case("crate at 5 m/s, scale 20 up to half a block", CRATE, 5, 4, close),
                new Case("crate at 250 m/s, scale 1", CRATE, 250, 30, null),
                new Case("crate at 250 m/s, scale 20 up to half a block", CRATE, 250, 30, close),
                new Case("crate at 50 m/s, scale 20 of a flight zone", CRATE, 50, 20, zone)));
    }

    /** @param scale l'échelle donnée aux deux engins, {@code null} : aucune */
    private record Case(String name, DefinitionRef definition, double speed, double gap, DistanceScale scale) {
    }

    private static void crashes(GameTestHelper helper, int x, List<Case> cases) {
        if (idle(helper)) {
            return;
        }
        physics().setEnvironment(FLIGHT, WEIGHTLESS);
        GameTestSequence sequence = helper.startSequence();
        for (int i = 0; i < cases.size(); i++) {
            Crash crash = new Crash(helper, cases.get(i), new Vec3(x + 8.5 + i * 2000, 150, 8.5));
            sequence.thenExecute(guard(crash::begin)).thenWaitUntil(crash.bench::loaded)
                    .thenExecute(guard(crash::spawn)).thenWaitUntil(crash::ready).thenIdle(20)
                    .thenExecute(guard(crash::launch)).thenWaitUntil(crash::over)
                    .thenExecute(guard(crash::end)).thenIdle(5);
        }
        sequence.thenExecute(guard(() -> physics().setEnvironment(FLIGHT, DimensionEnvironment.NONE))).thenSucceed();
    }

    /** Deux engins pareils dans le vide, l'un immobile, l'autre lancé une fois vers lui : ce que l'écouteur en dit. */
    private static final class Crash {
        private static final int AFTER = 40;
        private static final int LONGEST = 1500;
        private final Case one;
        private final Vec3 at;
        private final Bench bench;
        private final List<Row> rows = new ArrayList<>();
        private Assembly striker;
        private Assembly target;
        private int start;
        private boolean running;

        /** Un tick, après la physique. */
        private record Row(int tick, double x, double speed, double scale, double otherX, double otherSpeed, double otherScale) {
        }

        Crash(GameTestHelper helper, Case one, Vec3 at) {
            this.one = one;
            this.at = at;
            this.bench = new Bench(helper);
        }

        void begin() {
            bench.hold(at, 22);
        }

        void spawn() {
            striker = bench.spawn(one.definition(), at);
            target = bench.spawn(one.definition(), at.add(one.gap(), 0, 0));
            if (one.scale() != null) {
                striker.setDistanceScale(one.scale(), CAUSE);
                target.setDistanceScale(one.scale(), CAUSE);
            }
            bench.witness(at.add(one.gap() / 2, 0, 12));
        }

        void ready() {
            bench.simulated(striker);
            bench.simulated(target);
        }

        void launch() {
            Contacts.INSTANCE.arm(Set.of(striker.id(), target.id()));
            start = bench.tick();
            running = true;
            MinecraftForge.EVENT_BUS.register(this);
            striker.setLinearVelocity(new Vec3(one.speed(), 0, 0));
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void ticked(TickEvent.ServerTickEvent event) {
            if (running && event.phase == TickEvent.Phase.END && striker.isValid() && target.isValid()) {
                rows.add(new Row(bench.tick() - start, striker.transform().position().x, striker.linearVelocity().x,
                        striker.distanceScale(), target.transform().position().x, target.linearVelocity().x,
                        target.distanceScale()));
            }
        }

        void over() {
            List<Contacts.Seen> seen = Contacts.INSTANCE.seen;
            int now = bench.tick();
            if (seen.isEmpty() ? now - start < LONGEST : now - seen.get(0).tick() < AFTER) {
                throw new GameTestAssertException("still crashing: " + one.name() + ", " + rows.size() + " ticks");
            }
        }

        void end() {
            running = false;
            MinecraftForge.EVENT_BUS.unregister(this);
            List<Contacts.Seen> seen = Contacts.INSTANCE.disarm();
            double mass = striker.massProperties().map(MassProperties::mass).orElse(Double.NaN);
            log("%s: masses %.1f and %.1f kg, %.0f N.s for a perfectly soft hit (reduced mass x speed); %d events in the "
                    + "%d ticks after the first", one.name(), mass,
                    target.massProperties().map(MassProperties::mass).orElse(Double.NaN), mass / 2 * one.speed(),
                    seen.size(), AFTER);
            seen.stream().limit(12).forEach(each -> log("%s:   tick %d, %s, phase %s: %s hits %s, impulse %.3f N.s, "
                    + "approachSpeed %.4f, normal %s, nodes %d and %d", one.name(), each.tick() - start, each.thread(),
                    each.phase(), each.assembly().equals(striker.id()) ? "striker" : "target", each.contact().kind(),
                    each.contact().impulse(), each.contact().approachSpeed(), brief(each.contact().normal()),
                    each.contact().node(), each.contact().otherNode()));
            log("%s: by side: striker %d, target %d; ticks with a contact %s, events the striker hears in one of them %s; "
                    + "threads %s", one.name(), seen.stream().filter(each -> each.assembly().equals(striker.id())).count(),
                    seen.stream().filter(each -> each.assembly().equals(target.id())).count(),
                    seen.stream().map(each -> each.tick() - start).distinct().toList(),
                    seen.stream().filter(each -> each.assembly().equals(striker.id())).collect(Collectors.groupingBy(
                            each -> each.tick() - start, TreeMap::new, Collectors.counting())).values(),
                    seen.stream().map(Contacts.Seen::thread).distinct().toList());
            int first = seen.isEmpty() ? rows.size() : seen.get(0).tick() - start;
            for (int i = 1; i < rows.size(); i++) {
                Row row = rows.get(i);
                if (row.tick() >= first - 4 && row.tick() <= first + 2) {
                    log("%s:   tick %d, striker x %.4f (%.4f blocks this tick) at %.4f m/s scale %.3f; target x %.4f at "
                            + "%.4f m/s scale %.3f", one.name(), row.tick(), row.x() - at.x, row.x() - rows.get(i - 1).x(),
                            row.speed(), row.scale(), row.otherX() - at.x, row.otherSpeed(), row.otherScale());
                }
            }
            bench.close();
            bench.helper.assertTrue(!seen.isEmpty(), "no contact at all: " + one.name());
        }
    }

    /** Un engin lâché d'un peu haut sur une dalle, laissé à lui-même, puis tenu éveillé. */
    private static final class Rest {
        private final DefinitionRef definition;
        private final Vec3 at;
        private final Bench bench;
        private Assembly craft;
        private int from;

        Rest(GameTestHelper helper, DefinitionRef definition, Vec3 at) {
            this.definition = definition;
            this.at = at;
            this.bench = new Bench(helper);
        }

        void begin() {
            bench.hold(at, 1);
        }

        void drop() {
            BlockPos middle = BlockPos.containing(at.x, 99, at.z);
            BlockPos.betweenClosed(middle.offset(-6, 0, -6), middle.offset(6, 0, 6))
                    .forEach(block -> bench.level.setBlock(block, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS));
            craft = bench.spawn(definition, at);
            bench.witness(at.add(0, 2, 5));
            from = bench.tick();
            Contacts.INSTANCE.arm(Set.of(craft.id()));
        }

        void landed() {
            List<Contacts.Seen> seen = Contacts.INSTANCE.disarm();
            log("%s dropped on stone: %d events in 200 ticks; the first ones %s", definition.id(), seen.size(),
                    seen.stream().limit(6).map(each -> String.format(Locale.ROOT, "tick %d %s %.1f N.s at %.3f",
                            each.tick() - from, each.contact().kind(), each.contact().impulse(),
                            each.contact().approachSpeed())).toList());
            Contacts.INSTANCE.arm(Set.of(craft.id()));
        }

        /** Un newton vers le haut : de quoi l'empêcher de s'endormir, pas de le soulever. */
        void nudge() {
            craft.applyForce(new Vec3(0, 1, 0), null);
        }

        void report(String how) {
            List<Contacts.Seen> seen = Contacts.INSTANCE.disarm();
            double mass = craft.massProperties().map(MassProperties::mass).orElse(Double.NaN);
            double[] impulses = seen.stream().mapToDouble(each -> each.contact().impulse()).sorted().toArray();
            double[] speeds = seen.stream().mapToDouble(each -> Math.abs(each.contact().approachSpeed())).sorted().toArray();
            log("%s at rest, %s, 200 ticks: y %.4f, speed %.5f m/s, mass %.1f kg; %d events on %d ticks; impulse %s N.s "
                    + "(its weight during one tick: %.1f N.s); |approachSpeed| %s", definition.id(), how,
                    craft.transform().position().y, craft.linearVelocity().length(), mass, seen.size(),
                    seen.stream().map(Contacts.Seen::tick).distinct().count(), spread(impulses), mass * 9.81 * 0.05,
                    spread(speeds));
            Contacts.INSTANCE.arm(Set.of(craft.id()));
        }

        void end() {
            report("kept awake");
            Contacts.INSTANCE.disarm();
            double y = craft.transform().position().y;
            BlockPos middle = BlockPos.containing(at.x, 99, at.z);
            BlockPos.betweenClosed(middle.offset(-6, 0, -6), middle.offset(6, 0, 6))
                    .forEach(block -> bench.level.setBlock(block, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS));
            bench.close();
            bench.helper.assertTrue(y > 99 && y < 103, definition.id() + " is not on its floor: y " + y);
        }
    }

    // P4 : un rayon sur un engin

    @GameTest(template = "empty", batch = "spatialProbeRay", timeoutTicks = 4000)
    public static void probeRaycastOnACraft(GameTestHelper helper) {
        if (idle(helper)) {
            return;
        }
        physics().setEnvironment(FLIGHT, WEIGHTLESS);
        List<DefinitionRef> definitions = List.of(BUGGY, HULL, CRATE);
        GameTestSequence sequence = helper.startSequence();
        for (int i = 0; i < definitions.size(); i++) {
            Rays rays = new Rays(helper, definitions.get(i), new Vec3(270_008.5 + i * 2000, 150, 8.5));
            sequence.thenExecute(guard(rays::begin)).thenWaitUntil(rays.bench::loaded).thenExecute(guard(rays::spawn))
                    .thenWaitUntil(rays::ready).thenIdle(20).thenExecuteFor(100, guard(rays::warm))
                    .thenIdle(1).thenExecute(guard(rays::sides)).thenIdle(1)
                    .thenExecuteFor(Rays.ROWS, guard(rays::row)).thenExecuteFor(Rays.TICKS, guard(rays::exhaust))
                    .thenExecute(guard(rays::end)).thenIdle(5);
        }
        sequence.thenExecute(guard(() -> physics().setEnvironment(FLIGHT, DimensionEnvironment.NONE))).thenSucceed();
    }

    private static final class Rays {
        /** Une grille de rayons vus du dessus, une rangée par tick : loin sous le budget. */
        private static final int ROWS = 24;
        private static final int TICKS = 200;
        /** De quoi rendre la main si le budget ne s'épuise jamais. */
        private static final int MOST = 200_000;
        private final DefinitionRef definition;
        private final Vec3 at;
        private final Bench bench;
        private final Set<String> parts = new TreeSet<>();
        private final Set<String> nodes = new TreeSet<>();
        private final List<Integer> exact = new ArrayList<>();
        private final List<Double> nanos = new ArrayList<>();
        private Assembly craft;
        private int row;
        private int shot;
        private int hits;
        private int vague;
        private int never;
        /** Un rayon qui traverse la boîte de l'engin sans toucher ses formes. */
        private Vec3 beside;
        private int besideHits;
        private int besideShots;
        private String approximate = "none";

        Rays(GameTestHelper helper, DefinitionRef definition, Vec3 at) {
            this.definition = definition;
            this.at = at;
            this.bench = new Bench(helper);
        }

        void begin() {
            bench.hold(at, 1);
        }

        void spawn() {
            craft = bench.spawn(definition, at);
            bench.witness(at.add(0, 0, 12));
        }

        void ready() {
            bench.simulated(craft);
        }

        private Optional<RayHit> cast(Vec3 from, Vec3 to) {
            return physics().raycast(bench.level, from, to, null);
        }

        /** Les premiers rayons d'un serveur coûtent bien plus que les suivants : ils ne comptent pas. */
        void warm() {
            Vec3 centre = craft.entity().getBoundingBox().getCenter();
            for (int i = 0; i < 10; i++) {
                cast(centre.add(0, 10, 0), centre.subtract(0, 10, 0));
            }
        }

        void sides() {
            AABB box = craft.entity().getBoundingBox();
            Vec3 centre = box.getCenter();
            log("%s: entity box %.2f x %.2f x %.2f", definition.id(), box.getXsize(), box.getYsize(), box.getZsize());
            for (Vec3 from : List.of(new Vec3(0, 10, 0), new Vec3(10, 0, 0), new Vec3(0, 0, 10))) {
                RayHit hit = cast(centre.add(from), centre.subtract(from)).orElse(null);
                log("%s: ray from %s through its centre: %s", definition.id(), brief(from), hit == null ? "nothing"
                        : String.format(Locale.ROOT, "part %s, node %s, distance %.3f, normal %s, approximate %b, itself %b",
                                hit.part(), hit.node(), hit.distance(), brief(hit.normal()), hit.approximate(),
                                hit.assembly().id().equals(craft.id())));
            }
        }

        void row() {
            AABB box = craft.entity().getBoundingBox();
            for (int i = 0; i < ROWS; i++) {
                Vec3 from = new Vec3(box.minX + (i + 0.5) / ROWS * box.getXsize(), box.maxY + 5,
                        box.minZ + (row + 0.5) / ROWS * box.getZsize());
                shot++;
                Optional<RayHit> found = cast(from, from.subtract(0, 20, 0));
                if (found.isEmpty()) {
                    beside = from;
                }
                found.ifPresent(hit -> {
                    hits++;
                    if (hit.approximate()) {
                        vague++;
                    }
                    parts.add(hit.part().orElse("(none)"));
                    nodes.add(hit.node().orElse("(none)"));
                });
            }
            row++;
        }

        /** Dans un seul tick, le même rayon jusqu'à ce qu'il se dise approché. */
        void exhaust() {
            Vec3 centre = craft.entity().getBoundingBox().getCenter();
            Vec3 from = centre.add(0, 10, 0);
            Vec3 to = centre.subtract(0, 10, 0);
            long start = System.nanoTime();
            for (int i = 0; i < MOST; i++) {
                RayHit hit = cast(from, to).orElseThrow(() -> new GameTestAssertException("the ray misses the craft"));
                if (hit.approximate()) {
                    nanos.add((System.nanoTime() - start) / (double) Math.max(1, i));
                    exact.add(i);
                    approximate = "part " + hit.part() + ", node " + hit.node() + ", distance "
                            + String.format(Locale.ROOT, "%.3f", hit.distance());
                    if (beside != null) {
                        besideShots++;
                        besideHits += cast(beside, beside.subtract(0, 20, 0)).isPresent() ? 1 : 0;
                    }
                    return;
                }
            }
            never++;
        }

        void end() {
            int[] counts = exact.stream().mapToInt(Integer::intValue).sorted().toArray();
            double[] costs = nanos.stream().mapToDouble(Double::doubleValue).sorted().toArray();
            log("%s: %d rays from above, one row a tick: %d hits, %d approximate; parts %s, nodes %s", definition.id(), shot,
                    hits, vague, parts, nodes);
            log("%s: exact rays in one tick before the first approximate one, over %d ticks: %s; first %s, last %s; %d ticks "
                    + "never ran out; one ray costs %s ns", definition.id(), exact.size(),
                    spread(Arrays.stream(counts).asDoubleStream().toArray()), exact.subList(0, Math.min(10, exact.size())),
                    exact.subList(Math.max(0, exact.size() - 10), exact.size()), never, spread(costs));
            log("%s: an approximate hit says: %s; a ray that misses its shapes inside its box, once the budget is spent: "
                    + "%d hits out of %d", definition.id(), approximate, besideHits, besideShots);
            bench.close();
            bench.helper.assertTrue(hits > 0 && exact.size() + never == TICKS, "no ray was really cast");
        }
    }

    // P5 : un engin rapide devant des météorites

    /** Une file de météorites immobiles sur la course d'un engin : combien il en croise, combien disent l'avoir touché. */
    @GameTest(template = "empty", batch = "spatialProbeMeteorDrone", timeoutTicks = 3000)
    public static void probeFastDroneMeetsMeteors(GameTestHelper helper) {
        meteors(helper, 60, false);
    }

    @GameTest(template = "empty", batch = "spatialProbeMeteor", timeoutTicks = 3000)
    public static void probeFastCraftMeetsAMeteor(GameTestHelper helper) {
        meteors(helper, 61, true);
    }

    private static void meteors(GameTestHelper helper, int slot, boolean engine) {
        if (idle(helper)) {
            return;
        }
        Line line = new Line(helper, slot, engine);
        helper.startSequence()
                .thenExecute(guard(line::begin))
                .thenWaitUntil(line::ready).thenIdle(20)
                .thenExecute(guard(line::prepare))
                .thenWaitUntil(line::loaded).thenIdle(10)
                .thenExecute(guard(line::launch))
                .thenWaitUntil(line::over)
                .thenExecute(guard(line::end))
                .thenSucceed();
    }

    private static final class Line {
        private static final int COUNT = 90;
        private static final double APART = 10;
        /** 100 blocs par tick : en mètres par seconde, à l'échelle 1. */
        private static final double SPEED = 2000;
        /** Les météorites sont un peu au-dessus de la course : sous les 4 blocs du réglage, sans toucher la coque. */
        private static final double ABOVE = 3;
        private final GameTestHelper helper;
        private final FlightGameTests.Sky sky;
        private final boolean engine;
        private final UUID id;
        private final List<Meteor> line = new ArrayList<>();
        private final Set<UUID> hit = new HashSet<>();
        private final Set<UUID> met = new HashSet<>();
        private final List<Vec3d> path = new ArrayList<>();
        private Vec3d from;
        private boolean running;

        Line(GameTestHelper helper, int slot, boolean engine) {
            this.helper = helper;
            this.sky = new FlightGameTests.Sky(helper, slot);
            this.engine = engine;
            Settings.hold(SpaceConfig.AXION_RADIAL_GRAVITY, false);
            Settings.hold(SpaceConfig.RECENTER_RADIUS, 4600d);
            Settings.hold(SpaceConfig.HOLD_UNMANNED, false);
            Settings.hold(SpaceConfig.METEOR_MAX_ACTIVE, 200);
            Settings.hold(SpaceConfig.METEOR_MAX_PER_AREA, 200);
            Settings.hold(SpaceConfig.METEOR_ANNOUNCE, false);
            // Une dizaine de météorites de 100 kg par tick renverraient l'engin d'où il vient : on compte ici les rencontres.
            Settings.hold(SpaceConfig.METEOR_IMPULSE_EFFICIENCY, 0d);
            sky.space.meteors().clear();
            this.id = sky.craft(engine ? TestDeclarations.TWO_SEATS : TestDrone.TYPE);
        }

        void begin() {
            helper.assertTrue(Settings.settled(), "settings");
            sky.fly(id, sky.offset(0));
        }

        void ready() {
            if (engine) {
                sky.ready(id);
            } else {
                helper.assertTrue(sky.vessels.bodyOf(id).isPresent(), "no drone yet");
            }
        }

        private Vec3d craft() {
            return sky.body(id).location().position();
        }

        void prepare() {
            if (engine) {
                sky.pilot(id, GameType.CREATIVE);
                Assembly craft = assembly();
                physics().setDimensionSpeedCap(sky.level.dimension(), OptionalDouble.of(3000));
                craft.forceMaxSpeed(CAUSE, 3000);
                // La zone de vol raccourcit les distances vingt fois : sans elle, 2 000 m/s font bien 100 blocs par tick.
                craft.setDistanceScale(DistanceScale.NONE, CAUSE);
            }
            sky.runway(id, 1800);
        }

        void loaded() {
            Vec3d at = craft();
            List<BlockPos> along = new ArrayList<>();
            for (int x = 0; x <= 1792; x += 16) {
                along.add(BlockPos.containing(at.x() + x, 128, at.z()));
            }
            if (!Chunks.ready(sky.level, along)) {
                Chunks.pace(sky.level);
                throw new GameTestAssertException("the runway is not loaded yet");
            }
        }

        private Assembly assembly() {
            return AxionApi.get().assemblies().byId(sky.body(id).key().orElseThrow()).orElseThrow();
        }

        void launch() {
            from = craft();
            for (int i = 0; i < COUNT; i++) {
                line.add(sky.space.meteors().spawn(sky.level, MeteorSpec.builder(new Id(EriniumSpace.ID, "test_meteor"),
                        from.plus(new Vec3d(250 + i * APART, ABOVE, 0)), Vec3d.ZERO, 100, 0.5)
                        .trajectory(new Id(EriniumSpace.ID, "test_straight")).build()));
            }
            MinecraftForge.EVENT_BUS.register(this);
            running = true;
            if (!engine) {
                // Sa vitesse dit que ce qu'il fait en un tick est un chemin, et non un saut.
                sky.drone(id).velocity = new Vec3d(SPEED * TestDrone.FACTOR, 0, 0);
            }
            if (engine) {
                sky.body(id).setMotion(new Vec3d(SPEED, 0, 0), Vec3d.ZERO);
            }
        }

        @SubscribeEvent
        public void hit(MeteorVehicleHitEvent event) {
            if (event.vessel().equals(id)) {
                hit.add(event.meteor().id());
            }
        }

        @SubscribeEvent
        public void met(MeteorEntityHitEvent event) {
            met.add(event.meteor().id());
        }

        /** Avant le tick de l'espace, qui mène les météorites : la place que l'engin a en fin de tick. */
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void ticked(TickEvent.ServerTickEvent event) {
            if (!running || event.phase != TickEvent.Phase.END || sky.vessels.bodyOf(id).isEmpty()) {
                return;
            }
            if (!engine) {
                WorldPos now = sky.drone(id).location();
                sky.drone(id).location = new WorldPos(now.dimension(), now.position().plus(new Vec3d(SPEED * 0.05, 0, 0)),
                        now.orientation());
            }
            path.add(craft());
        }

        void over() {
            if (path.size() < 200 && (path.isEmpty() || path.get(path.size() - 1).x() < from.x() + 250 + COUNT * APART + 100)) {
                throw new GameTestAssertException("still flying: " + path.size() + " ticks");
            }
        }

        void end() {
            running = false;
            MinecraftForge.EVENT_BUS.unregister(this);
            double reach = SpaceConfig.METEOR_CRAFT_HIT_RADIUS.get();
            Set<UUID> crossed = new HashSet<>();
            Set<UUID> sampled = new HashSet<>();
            double fastest = 0;
            Vec3d before = from;
            for (Vec3d after : path) {
                fastest = Math.max(fastest, after.minus(before).length());
                for (Meteor each : line) {
                    if (distance(before, after, each.position()) <= reach) {
                        crossed.add(each.id());
                    }
                    if (after.minus(each.position()).length() <= reach) {
                        sampled.add(each.id());
                    }
                }
                before = after;
            }
            log("%s against %d still meteors %s blocks apart, %s blocks above its path: %d ticks, %s blocks each, fastest %.3f; "
                    + "within %.1f blocks of its path %d, of its place at the end of a tick %d; vehicle hits published %d "
                    + "(%d of them crossed), entity hits published %d; states %s", engine ? "AxionEngine craft" : "mod body",
                    COUNT, APART, ABOVE, path.size(), path.stream().limit(6).map(each -> String.format(Locale.ROOT, "%.2f",
                            each.x() - from.x())).toList(), fastest, reach, crossed.size(), sampled.size(), hit.size(),
                    hit.stream().filter(crossed::contains).count(), met.size(),
                    line.stream().collect(Collectors.groupingBy(Meteor::state, Collectors.counting())));
            if (engine) {
                physics().setDimensionSpeedCap(sky.level.dimension(), OptionalDouble.empty());
            }
            sky.space.meteors().clear();
            Settings.reset();
            sky.close();
            helper.assertTrue(crossed.size() > COUNT / 2 && fastest > 90, "the craft did not cross the line: "
                    + crossed.size() + " meteors, " + fastest + " blocks at most in one tick");
            crossed.removeAll(hit);
            helper.assertTrue(crossed.isEmpty(), crossed.size() + " meteors were crossed and not hit");
        }

        private static double distance(Vec3d from, Vec3d to, Vec3d point) {
            Vec3d whole = to.minus(from);
            double length = whole.x() * whole.x() + whole.y() * whole.y() + whole.z() * whole.z();
            Vec3d toPoint = point.minus(from);
            double along = length == 0 ? 0 : (toPoint.x() * whole.x() + toPoint.y() * whole.y() + toPoint.z() * whole.z())
                    / length;
            return from.plus(whole.scale(Math.max(0, Math.min(1, along)))).minus(point).length();
        }
    }

    // P6 : mourir dans un monde de vol

    /** À pied dans la zone de vol, puis à bord : la réapparition est déviée vers un autre monde, puis vers l'engin. */
    @GameTest(template = "empty", batch = "spatialProbeRespawn", timeoutTicks = 3000)
    public static void probeRespawnFromAFlightWorld(GameTestHelper helper) {
        if (idle(helper)) {
            return;
        }
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 62);
        ServerLevel other = sky.server.getLevel(FLIGHT);
        helper.assertTrue(other != null, "no test_flight dimension");
        UUID craft = sky.craft(TestDeclarations.TWO_SEATS);
        Death afoot = new Death(helper, sky, craft, false, other);
        Death aboard = new Death(helper, sky, craft, true, sky.level);
        helper.startSequence()
                .thenExecute(guard(() -> sky.fly(craft, sky.offset(0))))
                .thenWaitUntil(() -> sky.ready(craft)).thenIdle(20)
                .thenExecute(guard(afoot::begin)).thenIdle(5)
                .thenExecute(guard(afoot::die)).thenIdle(5)
                .thenExecute(guard(afoot::click)).thenIdle(1)
                .thenExecute(guard(() -> afoot.look("one tick later"))).thenIdle(60)
                .thenExecute(guard(() -> afoot.look("sixty ticks later")))
                .thenExecute(guard(afoot::end)).thenIdle(5)
                .thenExecute(guard(aboard::begin)).thenIdle(5)
                .thenExecute(guard(aboard::die)).thenIdle(5)
                .thenExecute(guard(aboard::click)).thenIdle(1)
                .thenExecute(guard(() -> aboard.look("one tick later"))).thenIdle(60)
                .thenExecute(guard(() -> aboard.look("sixty ticks later")))
                .thenExecute(guard(aboard::end))
                .thenExecute(guard(sky::close))
                .thenSucceed();
    }

    /** Un joueur qui meurt, et ce que chaque événement voit de lui, dans l'ordre. */
    private static final class Death {
        private final GameTestHelper helper;
        private final FlightGameTests.Sky sky;
        private final UUID craft;
        private final boolean aboard;
        private final ServerLevel to;
        private final String name;
        private ServerPlayer player;
        private UUID id;
        private Vec3 place;
        private int order;
        private int start;
        private int deaths;
        private int drops;
        private int respawns;
        private boolean held;

        Death(GameTestHelper helper, FlightGameTests.Sky sky, UUID craft, boolean aboard, ServerLevel to) {
            this.helper = helper;
            this.sky = sky;
            this.craft = craft;
            this.aboard = aboard;
            this.to = to;
            this.name = aboard ? "death aboard" : "death afoot";
        }

        void begin() {
            player = aboard ? sky.pilot(craft, GameType.SURVIVAL) : sky.near(craft, GameType.SURVIVAL, 5);
            id = player.getUUID();
            player.getInventory().add(new ItemStack(Items.DIAMOND, 3));
            Vec3d at = sky.at(craft);
            place = aboard ? new Vec3(at.x(), at.y() + 1.5, at.z()) : new Vec3(290_008.5, 150, 8.5);
            TestPlayers.drainBorders(player);
            MinecraftForge.EVENT_BUS.register(this);
        }

        void die() {
            start = sky.server.getTickCount();
            log("%s: in %s, %s", name, player.level().dimension().location(), seat(player));
            player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
            log("%s: after the blow, health %.1f, %s", name, player.getHealth(), seat(player));
        }

        /** Ce que fait le serveur quand le joueur clique « Réapparaître ». */
        void click() {
            player.connection.handleClientCommand(
                    new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            look("when the click is handled");
            log("%s: worlds told to the client, in order: %s", name, worlds());
        }

        void look(String when) {
            ServerPlayer now = sky.server.getPlayerList().getPlayer(id);
            held = now != null && now.level() == to && now.position().distanceTo(place) < 8 && now.isAlive()
                    && to.getEntity(id) == now && to.players().contains(now) && now.connection.player == now;
            log("%s, %s: %s in %s at %s, %.2f blocks from where it was sent, health %.1f, alive %b, known by its world %b, the "
                    + "connection follows it %b, %s; it holds: %b", name, when, now == player ? "same player object" : "new "
                    + "player object", now == null ? "nowhere" : now.level().dimension().location(),
                    now == null ? "" : brief(now.position()), now == null ? Double.NaN : now.position().distanceTo(place),
                    now == null ? 0 : now.getHealth(), now != null && now.isAlive(), now != null && to.getEntity(id) == now,
                    now != null && now.connection.player == now, now == null ? "" : seat(now), held);
        }

        void end() {
            MinecraftForge.EVENT_BUS.unregister(this);
            ServerPlayer now = sky.server.getPlayerList().getPlayer(id);
            if (now != null) {
                now.stopRiding();
                sky.server.getPlayerList().remove(now);
            }
            helper.assertTrue(deaths == 1 && drops == 1 && respawns == 1, name + ": " + deaths + " deaths, " + drops
                    + " drops, " + respawns + " respawns");
        }

        private String seat(Entity entity) {
            return "riding " + entity.isPassenger() + ", crew of " + sky.vessels.vesselOf(entity.getUUID())
                    .map(vessel -> vessel.id().equals(craft) ? "the craft" : "another vessel").orElse("nothing");
        }

        private void heard(String event, Entity entity, String more) {
            log("%s: event %d, tick %d: %s in %s at %s, %s%s", name, ++order, sky.server.getTickCount() - start, event,
                    entity.level().dimension().location(), brief(entity.position()), seat(entity), more);
        }

        private boolean mine(Entity entity) {
            return entity instanceof ServerPlayer && entity.getUUID().equals(id);
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void dyingFirst(LivingDeathEvent event) {
            if (mine(event.getEntity())) {
                deaths++;
                heard("LivingDeathEvent, first listener", event.getEntity(), ", cause " + event.getSource().getMsgId());
            }
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void dyingLast(LivingDeathEvent event) {
            if (mine(event.getEntity())) {
                heard("LivingDeathEvent, last listener", event.getEntity(), "");
            }
        }

        @SubscribeEvent
        public void dropping(LivingDropsEvent event) {
            if (mine(event.getEntity())) {
                drops++;
                heard("LivingDropsEvent", event.getEntity(), ", " + event.getDrops().size() + " stacks, cause "
                        + event.getSource().getMsgId());
            }
        }

        @SubscribeEvent
        public void cloned(PlayerEvent.Clone event) {
            if (mine(event.getEntity())) {
                heard("PlayerEvent.Clone", event.getEntity(), ", was death " + event.isWasDeath() + ", the old one in "
                        + event.getOriginal().level().dimension().location());
            }
        }

        @SubscribeEvent
        public void left(EntityLeaveLevelEvent event) {
            if (mine(event.getEntity())) {
                heard("EntityLeaveLevelEvent", event.getEntity(), ", reason " + event.getEntity().getRemovalReason());
            }
        }

        @SubscribeEvent
        public void joined(EntityJoinLevelEvent event) {
            if (mine(event.getEntity())) {
                heard("EntityJoinLevelEvent", event.getEntity(), "");
            }
        }

        @SubscribeEvent
        public void changed(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (mine(event.getEntity())) {
                heard("PlayerChangedDimensionEvent", event.getEntity(), ", from " + event.getFrom().location());
            }
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void respawned(PlayerEvent.PlayerRespawnEvent event) {
            if (!mine(event.getEntity())) {
                return;
            }
            respawns++;
            ServerPlayer back = (ServerPlayer) event.getEntity();
            heard("PlayerRespawnEvent", back, "");
            back.teleportTo(to, place.x, place.y, place.z, 0, 0);
            log("%s: teleported in the event, now in %s", name, back.level().dimension().location());
            if (aboard) {
                log("%s: seated in the event: %b, %s", name, sky.body(craft).sit(DRIVER, back), seat(back));
            }
        }

        private List<String> worlds() {
            var channel = (EmbeddedChannel) player.connection.connection.channel();
            channel.runPendingTasks();
            List<String> worlds = new ArrayList<>();
            Object message;
            while ((message = channel.readOutbound()) != null) {
                if (message instanceof ClientboundRespawnPacket respawn) {
                    worlds.add(respawn.getDimension().location().toString());
                }
            }
            return worlds;
        }
    }

    // Les outils

    /** Ce que l'écouteur a reçu, et à quel moment du tick. Fil du serveur. */
    private static final class Contacts implements ContactListener {
        private static final Contacts INSTANCE = new Contacts();
        private volatile Set<UUID> watched = Set.of();
        private volatile List<Seen> seen = List.of();
        private volatile String phase = "?";
        private int tick;

        private record Seen(int tick, String thread, String phase, UUID assembly, Contact contact) {
        }

        void arm(Set<UUID> assemblies) {
            disarm();
            seen = Collections.synchronizedList(new ArrayList<>());
            watched = Set.copyOf(assemblies);
            MinecraftForge.EVENT_BUS.register(this);
        }

        List<Seen> disarm() {
            List<Seen> result = List.copyOf(seen);
            if (!watched.isEmpty()) {
                MinecraftForge.EVENT_BUS.unregister(this);
            }
            watched = Set.of();
            seen = List.of();
            return result;
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void server(TickEvent.ServerTickEvent event) {
            tick = event.getServer().getTickCount();
            phase = "server tick " + event.phase;
        }

        /** Les écouteurs de priorité ordinaire, le tick de l'espace compris, sont passés. */
        @SubscribeEvent(priority = EventPriority.LOW)
        public void afterTheSpaceTick(TickEvent.ServerTickEvent event) {
            phase = "server tick " + event.phase + " after the space tick";
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void level(TickEvent.LevelTickEvent event) {
            if (!event.level.isClientSide) {
                phase = "level tick " + event.phase + " of " + event.level.dimension().location();
            }
        }

        @Override
        public double minimumImpulse() {
            return watched.isEmpty() ? Double.POSITIVE_INFINITY : 0;
        }

        @Override
        public void contact(Assembly assembly, Contact contact) {
            if (watched.contains(assembly.id())) {
                seen.add(new Seen(tick, Thread.currentThread().getName(), phase, assembly.id(), contact));
            }
        }
    }

    /** Des chunks tenus, des engins, les joueurs qui les tiennent éveillés : tout ce qu'une sonde rend à la fin. */
    private static final class Bench {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final Chunks.Await wait;
        private final List<ChunkPos> forced = new ArrayList<>();
        private final List<BlockPos> places = new ArrayList<>();
        private final List<Assembly> crafts = new ArrayList<>();
        private final List<ServerPlayer> players = new ArrayList<>();

        Bench(GameTestHelper helper) {
            this.helper = helper;
            this.level = helper.getLevel().getServer().getLevel(FLIGHT);
            this.wait = new Chunks.Await(helper);
            helper.assertTrue(level != null, "no test_flight dimension");
        }

        int tick() {
            return level.getServer().getTickCount();
        }

        /** Tient trois rangées de chunks, d'un chunk derrière à {@code ahead} devant, vers l'est. */
        void hold(Vec3 at, int ahead) {
            ChunkPos middle = new ChunkPos(BlockPos.containing(at));
            for (int x = -1; x <= ahead; x++) {
                for (int z = -1; z <= 1; z++) {
                    ChunkPos chunk = new ChunkPos(middle.x + x, middle.z + z);
                    if (level.setChunkForced(chunk.x, chunk.z, true)) {
                        forced.add(chunk);
                    }
                    places.add(chunk.getWorldPosition().above(100));
                }
            }
        }

        void loaded() {
            wait.until(level, places);
        }

        Assembly spawn(DefinitionRef definition, Vec3 at) {
            Assembly craft = AxionApi.get().assemblies().spawn(level, definition, at, new Quaternionf());
            crafts.add(craft);
            return craft;
        }

        void witness(Vec3 at) {
            ServerPlayer player = TestPlayers.connected(helper);
            players.add(player);
            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.setNoGravity(true);
            player.teleportTo(level, at.x, at.y, at.z, 0, 0);
        }

        void simulated(Assembly craft) {
            helper.assertTrue(craft.isValid() && craft.massProperties().isPresent(), "craft not simulated yet");
        }

        void close() {
            crafts.stream().filter(Assembly::isValid).forEach(Assembly::remove);
            players.forEach(player -> level.getServer().getPlayerList().remove(player));
            forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
            crafts.clear();
            players.clear();
            forced.clear();
        }
    }

    private static boolean idle(GameTestHelper helper) {
        if (System.getProperty("eriniumspace.measure") == null) {
            helper.succeed();
            return true;
        }
        return AxionBodyGameTests.skipped(helper);
    }

    private static PhysicsService physics() {
        return AxionApi.get().physics();
    }

    /** Une exception dans une étape arrêterait tout le serveur d'essais : elle ne fait tomber que sa sonde. */
    private static Runnable guard(Runnable step) {
        return () -> {
            try {
                step.run();
            } catch (GameTestAssertException e) {
                throw e;
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("[spatial-probe] a step failed", e);
                throw new GameTestAssertException("a step failed: " + e);
            }
        };
    }

    private static String brief(Vec3 v) {
        return String.format(Locale.ROOT, "(%.3f, %.3f, %.3f)", v.x, v.y, v.z);
    }

    /** @param sorted des valeurs déjà rangées */
    private static String spread(double[] sorted) {
        return sorted.length == 0 ? "(none)" : String.format(Locale.ROOT, "min %.4f, median %.4f, max %.4f", sorted[0],
                sorted[sorted.length / 2], sorted[sorted.length - 1]);
    }

    private static void log(String format, Object... values) {
        EriniumSpace.LOGGER.info("[spatial-probe] {}", String.format(Locale.ROOT, format, values));
    }
}
