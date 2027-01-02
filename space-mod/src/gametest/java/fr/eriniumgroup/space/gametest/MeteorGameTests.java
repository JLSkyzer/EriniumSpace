package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.client.MeteorView;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorCraterEvent;
import fr.eriniumgroup.space.api.meteors.CraterProblem;
import fr.eriniumgroup.space.api.meteors.MeteorCrater;
import fr.eriniumgroup.space.api.meteors.MeteorEndEvent;
import fr.eriniumgroup.space.api.meteors.MeteorEntityHitEvent;
import fr.eriniumgroup.space.api.meteors.MeteorImpactEvent;
import fr.eriniumgroup.space.api.meteors.MeteorService;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.meteors.MeteorStep;
import fr.eriniumgroup.space.api.meteors.MeteorVehicleHitEvent;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.client.ClientView;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.meteors.Trajectory;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.server.structures.PlacementJob;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Lot 4, tâche 10 : les météorites. Chaque essai a son lot (les limites sont communes au serveur) et sa place à lui : une
 * dalle de pierre en plein ciel, loin de tout, sur des chunks forcés.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class MeteorGameTests {
    private static final Id KIND = new Id(EriniumSpace.ID, "test_meteor");
    /** Les météorites de cet espace de noms ont leur propre quota. */
    private static final Id QUOTA = new Id("eriniumspace_quota", "rock");
    private static final Id STRAIGHT = new Id(EriniumSpace.ID, "test_straight");
    private static final Id BEACON = new Id(EriniumSpace.ID, "test_beacon");
    /** Un cratère d'un bloc d'air au point touché, qui passe outre toutes les protections. */
    private static final Id RUTHLESS = new Id(EriniumSpace.ID, "test_ruthless");
    private static final Id DEEP = new Id(EriniumSpace.ID, "test_deep");
    private static final Id STORM = new Id(EriniumSpace.ID, "test_meteor_storm");
    private static final Id STORM_SCENARIO = new Id(EriniumSpace.ID, "test_meteor_scenario");
    private static final Id OVERWORLD = Id.parse("minecraft:overworld");
    /** Le dessus de la dalle : le premier bloc d'air. */
    private static final int FLOOR = 150;
    /** Au-dessus de tout relief : le monde d'essai est un monde ordinaire, à la graine tirée à chaque lancement. */
    private static final int HIGH = 150;
    private static final int DEPTH = 8;
    private static final int HALF = 20;

    /** Les météorites dont l'essai annule le choc. */
    private static final Set<UUID> CANCELLED_IMPACTS = new HashSet<>();
    private static final Map<UUID, MeteorImpactEvent> IMPACTS = new HashMap<>();
    private static final Map<UUID, MeteorVehicleHitEvent> HITS = new HashMap<>();
    /** Les météorites qu'un écouteur annule au choc, ou en touchant un engin ; et les fins annoncées de chacune. */
    private static final Set<UUID> CANCEL_ON_IMPACT = new HashSet<>();
    private static final Set<UUID> CANCEL_ON_HIT = new HashSet<>();
    /** Parmi ces dernières, celles que l'écouteur laisse ensuite continuer leur vol. */
    private static final Set<UUID> NOT_CONSUMED = new HashSet<>();
    private static final Map<UUID, Integer> ENDS = new HashMap<>();
    /** Ce que {@link MeteorCraterEvent} a dit du cratère de chaque météorite. */
    private static final Map<UUID, List<CraterProblem>> CRATER_PROBLEMS = new HashMap<>();
    /** Les entités que chaque météorite a rencontrées, et celles qu'un écouteur dévie à la première. */
    private static final Map<UUID, List<UUID>> MET = new HashMap<>();
    private static final Set<UUID> DEFLECTED = new HashSet<>();
    /** Les engins que chaque météorite a touchés, dans l'ordre ; celles que l'écouteur laisse continuer, ou annule. */
    private static final Map<UUID, List<UUID>> TOUCHED = new HashMap<>();
    private static final Set<UUID> THROUGH = new HashSet<>();
    private static final Set<UUID> CANCELLED_HITS = new HashSet<>();
    /** Les points que l'écouteur fait perdre, au lieu de ceux du moteur. */
    private static final Map<UUID, Double> POINTS = new HashMap<>();
    private static boolean listening;
    /** Où la tempête d'essai lance sa météorite ; {@code null} : nulle part. */
    private static Vec3d stormEntry;
    private static UUID stormMeteor;

    private MeteorGameTests() {
    }

    static void declare(RegisterSpaceEvent event) {
        event.meteorQuota(QUOTA.namespace(), 2);
        // Tout droit, sans pesanteur ni air : la loi d'un mod.
        event.meteorTrajectory(STRAIGHT, moment -> new MeteorStep(
                moment.position().plus(moment.velocity().scale(moment.seconds())), moment.velocity(), moment.mass()));
        // Une balise d'or à la place du bloc touché et au-dessus.
        event.meteorCrater(BEACON, impact -> {
            Blueprint.Builder plan = Blueprint.builder(1, 2, 1);
            plan.block(0, 0, 0, "minecraft:gold_block");
            plan.block(0, 1, 0, "minecraft:diamond_block");
            return Optional.of(new MeteorCrater(plan.build(), impact.block()));
        });
        event.meteorCrater(RUTHLESS, impact -> {
            Blueprint.Builder plan = Blueprint.builder(1, 1, 1);
            plan.block(0, 0, 0, "minecraft:air");
            return Optional.of(new MeteorCrater(plan.build(), impact.block(),
                    java.util.EnumSet.allOf(MeteorCrater.Protection.class)));
        });
        // Un cratère qui dépasse le fond du monde : de l'or au bloc touché, une place à creuser sous le monde.
        event.meteorCrater(DEEP, impact -> {
            int bottom = impact.level().getMinBuildHeight() - 1;
            int height = impact.block().getY() - bottom + 1;
            Blueprint.Builder plan = Blueprint.builder(1, height, 1);
            plan.block(0, 0, 0, "minecraft:air");
            plan.block(0, height - 1, 0, "minecraft:gold_block");
            return Optional.of(new MeteorCrater(plan.build(),
                    new BlockPos(impact.block().getX(), bottom, impact.block().getZ())));
        });
        event.eventType(new SpaceEventType() {
            @Override
            public Id id() {
                return STORM;
            }

            @Override
            public double interval() {
                return 0;
            }

            @Override
            public double duration() {
                return 600;
            }

            @Override
            public void onTick(EventContext context, SpaceEvent happening) {
                if (stormEntry != null && stormMeteor == null) {
                    stormMeteor = SpaceApi.require(context.server()).meteors().spawn(context.server().overworld(),
                            MeteorSpec.builder(KIND, stormEntry, Vec3d.ZERO, 100, 0.5).trajectory(STRAIGHT).build()).id();
                }
            }
        });
        event.scenario(new Scenario(STORM_SCENARIO, List.of(new Scenario.Step(STORM, 0))));
    }

    // Aides

    private static void listen() {
        if (listening) {
            return;
        }
        listening = true;
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MeteorImpactEvent.class, event -> {
            UUID id = event.impact().meteor().id();
            IMPACTS.put(id, event);
            if (CANCELLED_IMPACTS.contains(id)) {
                event.setCanceled(true);
            }
            if (CANCEL_ON_IMPACT.contains(id)) {
                event.impact().meteor().cancel();
            }
        });
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MeteorVehicleHitEvent.class, event -> {
            UUID id = event.meteor().id();
            HITS.put(id, event);
            TOUCHED.computeIfAbsent(id, ignored -> new ArrayList<>()).add(event.vessel());
            if (THROUGH.contains(id)) {
                event.setConsumed(false);
            }
            if (POINTS.containsKey(id)) {
                event.setDamagePoints(POINTS.get(id));
            }
            if (CANCELLED_HITS.contains(id)) {
                event.setCanceled(true);
            }
            if (CANCEL_ON_HIT.contains(id)) {
                event.setConsumed(!NOT_CONSUMED.contains(id));
                event.meteor().cancel();
            }
        });
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MeteorEntityHitEvent.class, event -> {
            UUID id = event.meteor().id();
            MET.computeIfAbsent(id, ignored -> new ArrayList<>()).add(event.entity().getUUID());
            if (DEFLECTED.contains(id)) {
                event.meteor().setVelocity(new Vec3d(20, 0, 0));
            }
        });
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MeteorEndEvent.class,
                event -> ENDS.merge(event.meteor().id(), 1, Integer::sum));
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MeteorCraterEvent.class,
                event -> CRATER_PROBLEMS.computeIfAbsent(event.meteor().id(), ignored -> new ArrayList<>())
                        .add(event.problem()));
    }

    /** Une place à soi : ses chunks, sa dalle, et de quoi tout défaire. */
    private static final class Area {
        final GameTestHelper helper;
        final ServerLevel level;
        final SpaceService space;
        final MeteorService meteors;
        final int x;
        final int z = 30_000;
        private final List<ChunkPos> forced = new ArrayList<>();
        private final Chunks.Await await;
        private final List<Zone> zones = new ArrayList<>();
        private final List<Region> regions = new ArrayList<>();
        private final List<Entity> entities = new ArrayList<>();
        private final List<UUID> crafts = new ArrayList<>();

        Area(GameTestHelper helper, int number) {
            Settings.reset();
            listen();
            this.helper = helper;
            this.level = helper.getLevel().getServer().overworld();
            this.space = SpaceApi.require(level.getServer());
            this.meteors = space.meteors();
            this.x = 30_008 + number * 1_000;
            this.await = new Chunks.Await(helper);
            // Ce qu'un essai tombé a laissé ne compte pas ici.
            meteors.clear();
            space.zones().all().stream().filter(zone -> zone.type().equals(EnvironmentOverride.TYPE)).map(Zone::id)
                    .toList().forEach(space.zones()::remove);
            ChunkPos middle = new ChunkPos(new BlockPos(x, FLOOR, z));
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    ChunkPos chunk = new ChunkPos(middle.x + dx, middle.z + dz);
                    if (level.setChunkForced(chunk.x, chunk.z, true)) {
                        forced.add(chunk);
                    }
                }
            }
        }

        void loaded() {
            List<BlockPos> around = new ArrayList<>();
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    around.add(new BlockPos(x + dx * 16, FLOOR, z + dz * 16));
                }
            }
            await.until(level, around);
        }

        /** La dalle de pierre et l'air au-dessus : le monde d'essai peut garder ce qu'un lancement d'avant y a fait. */
        void build() {
            fill(FLOOR - DEPTH, FLOOR - 1, Blocks.STONE);
            fill(FLOOR, FLOOR + 40, Blocks.AIR);
            level.getEntitiesOfClass(Entity.class, box(), each -> !(each instanceof ServerPlayer))
                    .forEach(Entity::discard);
        }

        private void fill(int from, int to, Block block) {
            BlockPos.betweenClosed(x - HALF, from, z - HALF, x + HALF, to, z + HALF).forEach(at -> {
                if (!level.getBlockState(at).is(block)) {
                    level.setBlock(at, block.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            });
        }

        AABB box() {
            return new AABB(x - HALF, FLOOR - DEPTH, z - HALF, x + HALF + 1, FLOOR + 40, z + HALF + 1);
        }

        /** Combien de blocs de ce type dans ces hauteurs. */
        int count(Block block, int from, int to) {
            int[] found = new int[1];
            BlockPos.betweenClosed(x - HALF, from, z - HALF, x + HALF, to, z + HALF).forEach(at -> {
                if (level.getBlockState(at).is(block)) {
                    found[0]++;
                }
            });
            return found[0];
        }

        /** Les blocs de la dalle qui ne sont plus de la pierre. */
        int dug() {
            return (2 * HALF + 1) * (2 * HALF + 1) * DEPTH - count(Blocks.STONE, FLOOR - DEPTH, FLOOR - 1);
        }

        /** Des conditions choisies autour de la dalle. */
        void air(double gravity, double pressure) {
            zones.add(space.zones().create(EnvironmentOverride.TYPE,
                    new Anchor(Ref.level(OVERWORLD), Motion.fixed(x, FLOOR + 10, z)), ZoneShapes.box(160, 160, 160),
                    EnvironmentOverride.data(Environment.builder().gravity(gravity).pressure(pressure).build())));
        }

        Region protect(Box box) {
            Region region = space.regions().request(RegionGameTests.PLAIN).at(OVERWORLD, List.of(box)).create();
            regions.add(region);
            return region;
        }

        ServerPlayer player() {
            ServerPlayer player = TestPlayers.connected(helper);
            player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.teleportTo(level, x + 0.5, FLOOR + 20, z + 0.5, 0, 0);
            entities.add(player);
            return player;
        }

        Vec3d at(double dx, double dy, double dz) {
            return new Vec3d(x + dx, FLOOR + dy, z + dz);
        }

        Meteor spawn(MeteorSpec.Builder spec) {
            return meteors.spawn(level, spec.seed(7).build());
        }

        /** Le corps d'un mod, immobile à cette place : ni AxionEngine ni pesanteur ne le bougent. */
        UUID craft(Vec3d at) {
            Id home = new Id(EriniumSpace.ID, "home");
            UUID id = space.vessels().request(TestDrone.TYPE).at(Destination.orbit(home)).create().id();
            crafts.add(id);
            space.vessels().land(id, home, fr.eriniumgroup.space.core.bodies.Surface.MAIN,
                    new WorldPos(OVERWORLD, at, Quat.IDENTITY));
            return id;
        }

        void embodied() {
            crafts.forEach(id -> helper.assertTrue(space.vessels().bodyOf(id).isPresent(), "no body yet"));
        }

        double points(Ref ref) {
            return space.integrity().of(ref).orElseThrow().component("hull").orElseThrow().points();
        }

        void points(Ref ref, double expected, String when) {
            helper.assertTrue(Math.abs(points(ref) - expected) < 1e-6, when + ": " + points(ref) + " points instead of "
                    + expected);
        }

        void close() {
            crafts.forEach(id -> {
                IntegrityGameTests.profile(space, Ref.vessel(id), null);
                if (space.vessels().get(id).isPresent()) {
                    space.vessels().remove(id);
                }
                TestDrone.CRAFTS.remove(id);
            });
            crafts.clear();
            meteors.clear();
            zones.forEach(zone -> {
                if (space.zones().get(zone.id()).isPresent()) {
                    space.zones().remove(zone.id());
                }
            });
            zones.clear();
            regions.forEach(region -> space.regions().remove(region.id()));
            regions.clear();
            entities.forEach(each -> {
                if (each instanceof ServerPlayer player) {
                    level.getServer().getPlayerList().remove(player);
                } else {
                    each.discard();
                }
            });
            entities.clear();
            forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
            forced.clear();
            stormEntry = null;
            Settings.reset();
        }
    }

    /** Une étape jouée une fois : tombée, elle défait la place. */
    private static Runnable step(Area area, Runnable action) {
        return () -> {
            try {
                action.run();
            } catch (GameTestAssertException e) {
                area.close();
                throw e;
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("meteor test step failed", e);
                area.close();
                // Levée telle quelle dans une suite, elle arrêterait le serveur d'essais et les autres essais avec lui.
                throw new GameTestAssertException(e.toString());
            }
        };
    }

    /** Une attente, rejouée à chaque tick tant qu'elle échoue. */
    private static Runnable until(Runnable check) {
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

    /** La place prête, dalle posée. */
    private static GameTestSequence ready(GameTestHelper helper, Area area) {
        return helper.startSequence()
                .thenWaitUntil(until(() -> {
                    helper.assertTrue(Settings.settled(), "settings");
                    area.loaded();
                }))
                .thenIdle(2)
                .thenExecute(step(area, area::build));
    }

    private static MeteorSpec.Builder meteor(Vec3d entry, Vec3d velocity, double mass) {
        return MeteorSpec.builder(KIND, entry, velocity, mass, 0.5);
    }

    private static void landed(GameTestHelper helper, Meteor meteor) {
        helper.assertTrue(meteor.state() != Meteor.State.ENTERING && meteor.state() != Meteor.State.FALLING,
                "still flying at " + meteor.position() + " after " + meteor.age() + " ticks");
    }

    private static void done(GameTestHelper helper, Meteor meteor) {
        landed(helper, meteor);
        helper.assertTrue(meteor.craterFailure().isEmpty(), "the crater failed: " + meteor.craterFailure());
        StructureJob<StructureResult> job = meteor.craterJob().orElse(null);
        helper.assertTrue(job != null, "no crater job yet (state " + meteor.state() + ")");
        helper.assertTrue(job.state() == StructureJob.State.DONE, "the crater is " + job.state() + ", "
                + job.failure().map(Object::toString).orElse(""));
    }

    private static List<FallingBlockEntity> shown(Area area) {
        return area.level.getEntities(EntityType.FALLING_BLOCK, new AABB(area.x - 60, FLOOR - DEPTH, area.z - 60,
                area.x + 60, FLOOR + 80, area.z + 60), each -> each.getTags().contains("eriniumspace_meteor"))
                .stream().map(FallingBlockEntity.class::cast).toList();
    }

    // Les rencontres, la déviation, les chunks, les protections

    /** Une créature sur le chemin, ni poussée ni blessée par le moteur. */
    private static Pig target(Area area, double height) {
        Pig pig = EntityType.PIG.create(area.level);
        pig.setNoAi(true);
        pig.setNoGravity(true);
        Vec3d at = area.at(0.5, height, 0.5);
        pig.moveTo(at.x(), at.y(), at.z(), 0, 0);
        area.level.addFreshEntity(pig);
        area.entities.add(pig);
        return pig;
    }

    /** Une météorite qui descend tout droit sur le milieu, sans cratère. */
    private static MeteorSpec.Builder falling(Area area) {
        return meteor(area.at(0.5, 20, 0.5), new Vec3d(0, -20, 0), 100).trajectory(STRAIGHT)
                .crater(MeteorSpec.NO_CRATER);
    }

    @GameTest(template = "empty", batch = "meteorEntities", timeoutTicks = 900)
    public static void aMeteorMeetsCreaturesAndTheModDecides(GameTestHelper helper) {
        Area area = new Area(helper, 30);
        Meteor[] meteors = new Meteor[2];
        Pig[] pig = new Pig[1];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    pig[0] = target(area, 6);
                    meteors[0] = area.spawn(falling(area));
                }))
                .thenWaitUntil(until(() -> landed(helper, meteors[0])))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(MET.getOrDefault(meteors[0].id(), List.of()).equals(List.of(pig[0].getUUID())),
                            "met " + MET.get(meteors[0].id()));
                    helper.assertTrue(meteors[0].position().y() < FLOOR + 1, "it stopped at " + meteors[0].position());
                    helper.assertTrue(pig[0].isAlive() && pig[0].getHealth() == pig[0].getMaxHealth(), "hurt");
                    Settings.hold(SpaceConfig.METEOR_STOP_AT_ENTITIES, true);
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(Settings.settled(), "settings")))
                .thenIdle(2)
                .thenExecute(step(area, () -> meteors[1] = area.spawn(falling(area))))
                .thenWaitUntil(until(() -> landed(helper, meteors[1])))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(meteors[1].state() == Meteor.State.IMPACTED && meteors[1].position().y() > FLOOR + 4,
                            "it went on: " + meteors[1].state() + " at " + meteors[1].position());
                    helper.assertTrue(pig[0].isAlive() && pig[0].getHealth() == pig[0].getMaxHealth(), "hurt");
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorDeflected", timeoutTicks = 900)
    public static void aMeteorCanBeDeflected(GameTestHelper helper) {
        Area area = new Area(helper, 31);
        Meteor[] meteors = new Meteor[2];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    target(area, 6);
                    meteors[0] = area.spawn(falling(area));
                    DEFLECTED.add(meteors[0].id());
                }))
                .thenIdle(40)
                .thenExecute(step(area, () -> {
                    Vec3d at = meteors[0].position();
                    helper.assertTrue(meteors[0].state() == Meteor.State.FALLING && at.y() > FLOOR + 3
                            && at.x() > area.x + 3, "not deflected: " + meteors[0].state() + " at " + at);
                    meteors[0].setMass(500);
                    helper.assertTrue(meteors[0].mass() == 500, "mass " + meteors[0].mass());
                    meteors[0].setPosition(area.at(3.5, 12, 3.5));
                    helper.assertTrue(meteors[0].position().equals(area.at(3.5, 12, 3.5)), "not moved");
                    try {
                        meteors[0].setVelocity(new Vec3d(1.0e8, 0, 0));
                        helper.fail("a velocity over meteors.maxSpeed was taken");
                    } catch (IllegalArgumentException expected) {
                        // Comme au lancement.
                    }
                    meteors[0].setVelocity(new Vec3d(0, -20, 0));
                }))
                .thenWaitUntil(until(() -> landed(helper, meteors[0])))
                .thenExecute(step(area, () -> {
                    Vec3d at = meteors[0].position();
                    helper.assertTrue(meteors[0].state() == Meteor.State.IMPACTED && Math.abs(at.x() - area.x - 3.5) < 1
                            && at.y() < FLOOR + 1, "it came down elsewhere: " + at);
                    // Finie, elle ne bouge plus.
                    meteors[0].setVelocity(new Vec3d(5, 0, 0));
                    helper.assertTrue(meteors[0].velocity().x() == 0, "a finished meteor changed");
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorWaits", timeoutTicks = 900)
    public static void aMeteorMayWaitForOrLoadUnloadedChunks(GameTestHelper helper) {
        Area area = new Area(helper, 32);
        Meteor[] meteors = new Meteor[3];
        ready(helper, area)
                .thenExecute(step(area, () -> area.air(0, 0)))
                .thenIdle(2)
                .thenExecute(step(area, () -> meteors[0] = area.spawn(meteor(area.at(0, HIGH, 0), new Vec3d(80, 0, 0), 100)
                        .trajectory(STRAIGHT).unloadedChunks(MeteorSpec.UnloadedChunks.WAIT))))
                .thenIdle(120)
                .thenExecute(step(area, () -> {
                    Vec3d at = meteors[0].position();
                    helper.assertTrue(meteors[0].state() == Meteor.State.FALLING && at.x() > area.x + 30
                            && at.x() < area.x + 400, "not waiting: " + meteors[0].state() + " at " + at);
                    helper.assertTrue(meteors[0].velocity().x() == 80, "its velocity changed: " + meteors[0].velocity());
                    helper.assertTrue(area.level.getChunkSource()
                            .getChunkNow((BlockPos.containing(at.x() + 8, at.y(), at.z()).getX() >> 4) + 1,
                                    area.z >> 4) == null, "the chunk ahead was loaded");
                    meteors[0].cancel();
                    // Sans demande de sa part, le réglage décide.
                    Settings.hold(SpaceConfig.METEOR_UNLOADED_CHUNKS, MeteorSpec.UnloadedChunks.LOAD);
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(Settings.settled(), "settings")))
                .thenIdle(2)
                .thenExecute(step(area, () -> meteors[1] = area.spawn(meteor(area.at(0, HIGH, 0), new Vec3d(80, 0, 0), 100)
                        .trajectory(STRAIGHT))))
                .thenWaitUntil(until(() -> {
                    Chunks.pace(area.level);
                    helper.assertTrue(meteors[1].position().x() > area.x + 450, "stuck " + meteors[1].state() + " at "
                            + meteors[1].position());
                }))
                .thenExecute(step(area, () -> {
                    meteors[1].cancel();
                    // Partie d'un chunk que personne n'a chargé, elle tombe jusqu'au sol.
                    meteors[2] = area.spawn(meteor(area.at(5_000, HIGH, 0), new Vec3d(0, -60, 0), 100).trajectory(STRAIGHT)
                            .crater(MeteorSpec.NO_CRATER));
                }))
                .thenWaitUntil(until(() -> {
                    Chunks.pace(area.level);
                    landed(helper, meteors[2]);
                }))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(meteors[2].state() == Meteor.State.IMPACTED,
                            "it ended " + meteors[2].state() + " at " + meteors[2].position());
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorRuthless", timeoutTicks = 900)
    public static void aCraterLawMayIgnoreProtections(GameTestHelper helper) {
        Area area = new Area(helper, 33);
        Meteor[] meteor = new Meteor[1];
        BlockPos struck = new BlockPos(area.x, FLOOR - 1, area.z);
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    area.level.setBlock(struck, Blocks.BEDROCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                    area.protect(new Box(area.x - HALF, FLOOR - DEPTH, area.z - HALF, area.x + HALF, FLOOR + 8,
                            area.z + HALF));
                    meteor[0] = area.spawn(meteor(area.at(0.5, 30, 0.5), new Vec3d(0, -60, 0), 2000).crater(RUTHLESS));
                }))
                .thenWaitUntil(until(() -> done(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(area.level.getBlockState(struck).isAir(), "kept " + area.level.getBlockState(struck));
                    helper.assertTrue(meteor[0].refusedCells() == 0, "refused " + meteor[0].refusedCells());
                    area.close();
                }))
                .thenSucceed();
    }

    /** Un grand cratère près du fond d'un monde dépasse sous lui : la part qui est dans le monde est posée quand même. */
    @GameTest(template = "empty", batch = "meteorDeep", timeoutTicks = 900)
    public static void aCraterReachingBelowTheWorldIsStillDug(GameTestHelper helper) {
        Area area = new Area(helper, 34);
        Meteor[] meteor = new Meteor[1];
        BlockPos struck = new BlockPos(area.x, FLOOR - 1, area.z);
        ready(helper, area)
                .thenExecute(step(area, () -> meteor[0] = area.spawn(meteor(area.at(0.5, 30, 0.5),
                        new Vec3d(0, -60, 0), 2000).trajectory(STRAIGHT).crater(DEEP))))
                .thenWaitUntil(until(() -> done(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(area.level.getBlockState(struck).is(Blocks.GOLD_BLOCK),
                            "found " + area.level.getBlockState(struck));
                    area.close();
                }))
                .thenSucceed();
    }

    // Le vol

    @GameTest(template = "empty", batch = "meteorFall", timeoutTicks = 600)
    public static void aMeteorFallsAndImpactsAtTheComputedPoint(GameTestHelper helper) {
        Area area = new Area(helper, 0);
        Meteor[] meteor = new Meteor[1];
        double[] expected = new double[1];
        boolean[] seen = new boolean[1];
        ready(helper, area)
                .thenExecute(step(area, () -> area.air(9.81, 0)))
                .thenIdle(2)
                .thenExecute(step(area, () -> {
                    Vec3d entry = area.at(-12, 30, 0);
                    Vec3d velocity = new Vec3d(8, -10, 0);
                    // La même trajectoire calculée à part, jusqu'au sol.
                    Trajectory.State state = new Trajectory.State(entry, velocity);
                    Trajectory.State before = state;
                    for (int i = 0; i < 1_000 && state.position().y() > FLOOR; i++) {
                        before = state;
                        state = Trajectory.step(state.position(), state.velocity(), 9.81, 0, 0, 1000, 0.05);
                    }
                    double share = (before.position().y() - FLOOR) / (before.position().y() - state.position().y());
                    expected[0] = before.position().x() + share * (state.position().x() - before.position().x());
                    meteor[0] = area.spawn(meteor(entry, velocity, 1000).block("minecraft:magma_block")
                            .crater(MeteorSpec.NO_CRATER));
                }))
                .thenIdle(5)
                .thenExecute(step(area, () -> {
                    List<FallingBlockEntity> visible = shown(area);
                    helper.assertTrue(visible.size() == 1, visible.size() + " blocks shown in flight");
                    FallingBlockEntity block = visible.get(0);
                    helper.assertTrue(block.getBlockState().is(Blocks.MAGMA_BLOCK), "shown as " + block.getBlockState());
                    // Au serveur, le bloc a pu faire son propre pas depuis que le moteur l'a posé : au plus une vitesse d'un tick.
                    Vec3d offset = new Vec3d(block.getX(), block.getY() + 0.49, block.getZ()).minus(meteor[0].position());
                    helper.assertTrue(offset.length() <= meteor[0].velocity().length() * 0.05 + 0.1, "the block is at "
                            + block.position() + ", the meteor at " + meteor[0].position());
                    seen[0] = true;
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenIdle(2)
                .thenExecute(step(area, () -> {
                    Vec3d at = meteor[0].position();
                    helper.assertTrue(meteor[0].state() == Meteor.State.IMPACTED, "it ended " + meteor[0].state());
                    helper.assertTrue(Math.abs(at.y() - FLOOR) < 0.01, "not on the ground: " + at);
                    helper.assertTrue(Math.abs(at.x() - expected[0]) < 0.5, "impact at x " + at.x() + ", computed "
                            + expected[0]);
                    helper.assertTrue(seen[0] && shown(area).isEmpty(), "the shown block stayed");
                    helper.assertTrue(area.dug() == 0 && area.count(Blocks.MAGMA_BLOCK, FLOOR, FLOOR + 40) == 0,
                            "the shown block changed the world");
                    helper.assertTrue(area.meteors.get(meteor[0].id()).orElse(null) == meteor[0], "forgotten at once");
                    // Un bloc affiché relu du disque après un arrêt ne revient pas.
                    FallingBlockEntity stale = EntityType.FALLING_BLOCK.create(area.level);
                    stale.setPos(area.x + 0.5, FLOOR + 5, area.z + 0.5);
                    stale.addTag("eriniumspace_meteor");
                    area.level.addLegacyChunkEntities(java.util.stream.Stream.of(stale));
                    helper.assertTrue(area.level.getEntity(stale.getUUID()) == null, "a saved meteor block came back");
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorThick", timeoutTicks = 600)
    public static void theMeteorBurnsUpInAThickAtmosphere(GameTestHelper helper) {
        Area area = new Area(helper, 1);
        Meteor[] meteor = new Meteor[2];
        ready(helper, area)
                .thenExecute(step(area, () -> area.air(9.81, 5_000)))
                .thenIdle(2)
                .thenExecute(step(area, () -> {
                    meteor[0] = area.spawn(meteor(area.at(-6, 30, 0), new Vec3d(0, -80, 0), 1000)
                            .crater(MeteorSpec.NO_CRATER));
                    meteor[1] = area.spawn(MeteorSpec.builder(KIND, area.at(6, 35, 0), new Vec3d(0, -900, 0), 50, 0.3)
                            .crater(MeteorSpec.NO_CRATER));
                }))
                .thenWaitUntil(until(() -> {
                    landed(helper, meteor[0]);
                    landed(helper, meteor[1]);
                }))
                .thenExecute(step(area, () -> {
                    EriniumSpace.LOGGER.info("[meteor] thick air: 1000 kg at 80 m/s arrived with {} kg at {} m/s; 50 kg at"
                            + " 900 m/s ended {} after {} ticks", meteor[0].mass(), meteor[0].velocity().length(),
                            meteor[1].state(), meteor[1].age());
                    helper.assertTrue(meteor[0].state() == Meteor.State.IMPACTED, "the big one ended " + meteor[0].state());
                    helper.assertTrue(meteor[0].mass() < 990, "no mass burnt: " + meteor[0].mass());
                    helper.assertTrue(meteor[0].velocity().length() < 50, "not slowed: " + meteor[0].velocity());
                    helper.assertTrue(meteor[0].radius() < 0.5, "the radius did not shrink");
                    helper.assertTrue(meteor[1].state() == Meteor.State.BURNED, "the small one ended " + meteor[1].state());
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorVacuum", timeoutTicks = 600)
    public static void noAblationInVacuum(GameTestHelper helper) {
        Area area = new Area(helper, 2);
        Meteor[] meteor = new Meteor[1];
        ready(helper, area)
                .thenExecute(step(area, () -> area.air(9.81, 0)))
                .thenIdle(2)
                .thenExecute(step(area, () -> meteor[0] = area.spawn(
                        meteor(area.at(0, 30, 0), new Vec3d(0, -80, 0), 1000).crater(MeteorSpec.NO_CRATER))))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(meteor[0].state() == Meteor.State.IMPACTED, "it ended " + meteor[0].state());
                    helper.assertTrue(meteor[0].mass() == 1000, "mass burnt in vacuum: " + meteor[0].mass());
                    helper.assertTrue(meteor[0].velocity().length() > 80, "slowed in vacuum: " + meteor[0].velocity());
                    area.close();
                }))
                .thenSucceed();
    }

    // Le cratère

    @GameTest(template = "empty", batch = "meteorCrater", timeoutTicks = 900)
    public static void anImpactDigsAPacedCrater(GameTestHelper helper) {
        Area area = new Area(helper, 3);
        Meteor[] meteor = new Meteor[1];
        long[] ticks = new long[4];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    Settings.hold(SpaceConfig.METEOR_CRATER_BLOCKS_PER_TICK, 16);
                    area.air(9.81, 0);
                }))
                .thenIdle(3)
                .thenExecute(step(area, () -> {
                    SpaceServer.get().resetMeteorMeasures();
                    meteor[0] = area.spawn(meteor(area.at(0, 30, 0), new Vec3d(0, -60, 0), 2000));
                }))
                .thenWaitUntil(until(() -> {
                    landed(helper, meteor[0]);
                    helper.assertTrue(meteor[0].craterJob().isPresent(), "no crater job: " + meteor[0].craterFailure());
                    ticks[0] = area.level.getServer().getTickCount();
                }))
                .thenWaitUntil(until(() -> {
                    // La durée du tick d'avant : ce que le serveur a vraiment mis, cratère compris.
                    MinecraftServer server = area.level.getServer();
                    ticks[2] = Math.max(ticks[2], server.tickTimes[(server.getTickCount() - 1) % 100]);
                    done(helper, meteor[0]);
                }))
                .thenExecute(step(area, () -> {
                    ticks[1] = area.level.getServer().getTickCount();
                    PlacementJob job = (PlacementJob) meteor[0].craterJob().orElseThrow();
                    int dug = area.dug();
                    EriniumSpace.LOGGER.info("[meteor] crater: {} blocks of the slab changed, {} replaced by the job, over {}"
                            + " ticks at 16 blocks per tick; longest job step {} us ({}), longest meteor tick {} us, longest"
                            + " server tick while digging {} us", dug, job.result().join().replaced(),
                            ticks[1] - ticks[0], job.maxStepNanos() / 1000, job.maxStepPhase(),
                            SpaceServer.get().meteorNanos()[1] / 1000, ticks[2] / 1000);
                    helper.assertTrue(dug >= 60, "a small crater: " + dug + " blocks");
                    helper.assertTrue(ticks[1] - ticks[0] >= dug / 16, "not paced: " + dug + " blocks in "
                            + (ticks[1] - ticks[0]) + " ticks");
                    helper.assertTrue(area.level.getBlockState(new BlockPos(area.x, FLOOR - 1, area.z)).isAir(),
                            "the centre is not dug");
                    helper.assertTrue(area.count(Blocks.STONE, FLOOR, FLOOR + 5) > 0, "no ejecta around the crater");
                    helper.assertTrue(area.space.structures().blueprints().isEmpty()
                            || area.space.structures().blueprints().stream()
                                    .noneMatch(plan -> plan.id().path().contains("meteor")), "a plan was left behind");
                    helper.assertTrue(job.maxStepNanos() < 200_000_000L, "a tick frozen by the crater: "
                            + job.maxStepNanos());
                    // Le même choc une seconde fois : le premier paie le chargement des classes et la compilation à chaud.
                    area.build();
                    SpaceServer.get().resetMeteorMeasures();
                    meteor[0] = area.spawn(meteor(area.at(0, 30, 0), new Vec3d(0, -60, 0), 2000));
                }))
                .thenWaitUntil(until(() -> done(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    EriniumSpace.LOGGER.info("[meteor] same crater again: longest meteor tick {} us",
                            SpaceServer.get().meteorNanos()[1] / 1000);
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorResources", timeoutTicks = 900)
    public static void theCraterLeavesTheDeclaredResources(GameTestHelper helper) {
        Area area = new Area(helper, 4);
        Meteor[] meteor = new Meteor[1];
        ready(helper, area)
                .thenExecute(step(area, () -> meteor[0] = area.spawn(
                        meteor(area.at(0, 30, 0), new Vec3d(0, -60, 0), 2000)
                                .resource("minecraft:iron_ore", 3).resource("minecraft:gold_block", 1))))
                .thenWaitUntil(until(() -> done(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(area.count(Blocks.IRON_ORE, FLOOR - DEPTH, FLOOR - 1) == 3, "iron: "
                            + area.count(Blocks.IRON_ORE, FLOOR - DEPTH, FLOOR - 1));
                    helper.assertTrue(area.count(Blocks.GOLD_BLOCK, FLOOR - DEPTH, FLOOR - 1) == 1, "gold: "
                            + area.count(Blocks.GOLD_BLOCK, FLOOR - DEPTH, FLOOR - 1));
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorProtected", timeoutTicks = 900)
    public static void aProtectedRegionKeepsItsBlocks(GameTestHelper helper) {
        Area area = new Area(helper, 5);
        Meteor[] meteor = new Meteor[1];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    // Tout ce qui est à l'est du centre est à quelqu'un.
                    area.protect(new Box(area.x + 1, FLOOR - DEPTH, area.z - HALF, area.x + HALF, FLOOR + 8,
                            area.z + HALF));
                    meteor[0] = area.spawn(meteor(area.at(0.5, 30, 0.5), new Vec3d(0, -60, 0), 2000)
                            .resource("minecraft:gold_block", 2));
                }))
                .thenWaitUntil(until(() -> done(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    int east = 0;
                    int eastAbove = 0;
                    int west = 0;
                    for (BlockPos at : BlockPos.betweenClosed(area.x - HALF, FLOOR - DEPTH, area.z - HALF, area.x + HALF,
                            FLOOR + 8, area.z + HALF)) {
                        boolean slab = at.getY() < FLOOR;
                        if (at.getX() > area.x) {
                            boolean same = slab ? area.level.getBlockState(at).is(Blocks.STONE)
                                    : area.level.getBlockState(at).isAir();
                            east += same ? 0 : slab ? 1 : 0;
                            eastAbove += same || slab ? 0 : 1;
                        } else if (slab && area.level.getBlockState(at).isAir()) {
                            west++;
                        }
                    }
                    helper.assertTrue(east == 0 && eastAbove == 0, east + " protected blocks changed, " + eastAbove
                            + " thrown into the region");
                    helper.assertTrue(west >= 20, "nothing dug outside the region: " + west);
                    helper.assertTrue(meteor[0].refusedCells() > 0, "no refused cell counted");
                    helper.assertTrue(IMPACTS.get(meteor[0].id()).refusedCells() == meteor[0].refusedCells(),
                            "the event says " + IMPACTS.get(meteor[0].id()).refusedCells());
                    area.close();
                }))
                .thenSucceed();
    }

    /** Un cratère qui attend le dit, une fois par motif ; son abandon aussi ; posé, il n'a plus rien à dire. */
    // Seul dans son lot : l'autre essai des cratères en attente retire toutes les météorites du serveur.
    @GameTest(template = "empty", batch = "meteorSaid", timeoutTicks = 900)
    public static void aCraterThatWaitsOrIsGivenUpSaysWhy(GameTestHelper helper) {
        Area area = new Area(helper, 35);
        Meteor[] meteor = new Meteor[2];
        List<StructureJob<StructureResult>> holding = new ArrayList<>();
        Id slab = new Id(EriniumSpace.ID, "test/crater_holder");
        Runnable hold = () -> holding.add(area.space.structures().place(slab).at(OVERWORLD,
                new BlockPos(area.x - 4, FLOOR - 4, area.z - 4)).replaceNonAir(true).pace(1).submit());
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    Blueprint.Builder plan = Blueprint.builder(9, 9, 9);
                    for (int x = 0; x < 9; x++) {
                        for (int z = 0; z < 9; z++) {
                            for (int y = 0; y < 9; y++) {
                                plan.block(x, y, z, "minecraft:dirt");
                            }
                        }
                    }
                    area.space.structures().register(slab, plan.build());
                    hold.run();
                    meteor[0] = area.spawn(meteor(area.at(0, 30, 0), new Vec3d(0, -60, 0), 2000));
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(meteor[0].craterProblem().isPresent(), "nothing said yet")))
                .thenIdle(60)
                .thenExecute(step(area, () -> {
                    CraterProblem waits = meteor[0].craterProblem().orElseThrow();
                    helper.assertTrue(waits.reason().equals(SpaceRefusedException.BUSY) && !waits.abandoned(),
                            "it says " + waits);
                    helper.assertTrue(meteor[0].craterFailure().isEmpty(), "failed already: " + meteor[0].craterFailure());
                    helper.assertTrue(area.meteors.awaitingCrater().contains(meteor[0]), "not listed as waiting");
                    helper.assertTrue(List.of(waits).equals(CRATER_PROBLEMS.get(meteor[0].id())),
                            "said " + CRATER_PROBLEMS.get(meteor[0].id()));
                    holding.get(0).cancel();
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(meteor[0].craterJob().isPresent(),
                        "no crater job: " + meteor[0].craterProblem())))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(meteor[0].craterProblem().isEmpty(), "still said: " + meteor[0].craterProblem());
                    helper.assertTrue(!area.meteors.awaitingCrater().contains(meteor[0]), "still listed as waiting");
                }))
                .thenWaitUntil(until(() -> done(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    Settings.hold(SpaceConfig.METEOR_CRATER_RETRY_SECONDS, 2);
                    area.build();
                    hold.run();
                    meteor[1] = area.spawn(meteor(area.at(0, 30, 0), new Vec3d(0, -60, 0), 2000));
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(
                        meteor[1].craterProblem().map(CraterProblem::abandoned).orElse(false),
                        "not given up: " + meteor[1].craterProblem())))
                .thenExecute(step(area, () -> {
                    CraterProblem gone = meteor[1].craterProblem().orElseThrow();
                    helper.assertTrue(gone.reason().equals(SpaceRefusedException.BUSY), "it says " + gone);
                    helper.assertTrue(meteor[1].craterFailure().equals(Optional.of(gone.message().text())),
                            "failure: " + meteor[1].craterFailure());
                    helper.assertTrue(CRATER_PROBLEMS.get(meteor[1].id()).stream().map(CraterProblem::abandoned).toList()
                            .equals(List.of(false, true)), "said " + CRATER_PROBLEMS.get(meteor[1].id()));
                    holding.get(1).cancel();
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(holding.get(1).state() == StructureJob.State.CANCELLED,
                        "the holder is " + holding.get(1).state())))
                .thenExecute(step(area, () -> {
                    area.space.structures().delete(slab);
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorCancelled", timeoutTicks = 600)
    public static void aCancelledImpactLeavesTheWorldUntouched(GameTestHelper helper) {
        Area area = new Area(helper, 6);
        Meteor[] meteor = new Meteor[1];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    meteor[0] = area.spawn(meteor(area.at(0, 30, 0), new Vec3d(0, -60, 0), 2000));
                    CANCELLED_IMPACTS.add(meteor[0].id());
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenIdle(20)
                .thenExecute(step(area, () -> {
                    helper.assertTrue(IMPACTS.containsKey(meteor[0].id()), "no impact event");
                    helper.assertTrue(meteor[0].state() == Meteor.State.CANCELLED, "it ended " + meteor[0].state());
                    helper.assertTrue(meteor[0].craterJob().isEmpty(), "a crater job");
                    helper.assertTrue(area.dug() == 0 && area.count(Blocks.STONE, FLOOR, FLOOR + 40) == 0,
                            "the world changed: " + area.dug());
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorUndone", timeoutTicks = 900)
    public static void anImpactCanBeUndone(GameTestHelper helper) {
        Area area = new Area(helper, 7);
        Meteor[] meteor = new Meteor[1];
        int[] dug = new int[1];
        ready(helper, area)
                .thenExecute(step(area, () -> Settings.hold(SpaceConfig.METEOR_CRATER_BLOCKS_PER_TICK, 8)))
                .thenIdle(3)
                .thenExecute(step(area, () -> meteor[0] = area.spawn(
                        meteor(area.at(0, 30, 0), new Vec3d(0, -60, 0), 2000))))
                .thenWaitUntil(until(() -> {
                    dug[0] = area.dug();
                    helper.assertTrue(dug[0] >= 8, "not digging yet: " + dug[0] + " " + meteor[0].craterFailure());
                }))
                .thenExecute(step(area, () -> {
                    StructureJob<StructureResult> job = meteor[0].craterJob().orElseThrow();
                    helper.assertTrue(job.state() == StructureJob.State.RUNNING, "already " + job.state());
                    job.cancel();
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(
                        meteor[0].craterJob().orElseThrow().state() == StructureJob.State.CANCELLED,
                        "the job is " + meteor[0].craterJob().orElseThrow().state())))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(area.dug() == 0, "not put back: " + area.dug() + " blocks of " + dug[0]);
                    helper.assertTrue(area.count(Blocks.STONE, FLOOR, FLOOR + 40) == 0, "ejecta left");
                    area.close();
                }))
                .thenSucceed();
    }

    /** Un mod qui annule la météorite depuis un écouteur, au choc ou sur un engin : elle ne fait plus rien, une fois. */
    @GameTest(template = "empty", batch = "meteorCancelledInside", timeoutTicks = 900)
    public static void aListenerCancellingTheMeteorStopsEverything(GameTestHelper helper) {
        Area area = new Area(helper, 15);
        UUID[] vessel = new UUID[1];
        Meteor[] meteor = new Meteor[3];
        long[] before = new long[2];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    Id home = new Id(EriniumSpace.ID, "home");
                    vessel[0] = area.space.vessels().request(TestDrone.TYPE).at(Destination.orbit(home)).create().id();
                    area.space.vessels().land(vessel[0], home, fr.eriniumgroup.space.core.bodies.Surface.MAIN,
                            new WorldPos(OVERWORLD, new Vec3d(area.x + 0.5, FLOOR, area.z + 0.5), Quat.IDENTITY));
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(area.space.vessels().bodyOf(vessel[0]).isPresent(),
                        "no body yet")))
                .thenExecute(step(area, () -> {
                    before[0] = area.meteors.count(Meteor.State.CANCELLED);
                    before[1] = area.meteors.count(Meteor.State.IMPACTED);
                    // Une au sol, loin de l'engin ; deux sur l'engin, l'une arrêtée par lui, l'autre qu'il laisserait passer.
                    meteor[0] = area.spawn(meteor(area.at(-12, 30, 0), new Vec3d(0, -60, 0), 2000));
                    meteor[1] = area.spawn(meteor(area.at(0.5, 20, 0.5), new Vec3d(0, -40, 0), 200).trajectory(STRAIGHT));
                    meteor[2] = area.spawn(meteor(area.at(0.5, 24, 0.5), new Vec3d(0, -40, 0), 200).trajectory(STRAIGHT)
                            .block("minecraft:magma_block"));
                    CANCEL_ON_IMPACT.add(meteor[0].id());
                    CANCEL_ON_HIT.add(meteor[1].id());
                    CANCEL_ON_HIT.add(meteor[2].id());
                    NOT_CONSUMED.add(meteor[2].id());
                }))
                .thenIdle(40)
                .thenExecute(step(area, () -> {
                    TestDrone drone = TestDrone.CRAFTS.get(vessel[0]);
                    helper.assertTrue(IMPACTS.containsKey(meteor[0].id()) && HITS.containsKey(meteor[1].id())
                            && HITS.containsKey(meteor[2].id()), "the listeners were not reached");
                    for (Meteor each : meteor) {
                        helper.assertTrue(each.state() == Meteor.State.CANCELLED, "it ended " + each.state());
                        helper.assertTrue(ENDS.get(each.id()) == 1, ENDS.get(each.id()) + " ends said");
                        helper.assertTrue(each.craterJob().isEmpty(), "a crater job for a cancelled meteor");
                    }
                    helper.assertTrue(area.meteors.count(Meteor.State.CANCELLED) == before[0] + 3
                            && area.meteors.count(Meteor.State.IMPACTED) == before[1], "counted "
                                    + (area.meteors.count(Meteor.State.CANCELLED) - before[0]) + " cancelled, "
                                    + (area.meteors.count(Meteor.State.IMPACTED) - before[1]) + " impacted");
                    helper.assertTrue(drone.impulses.isEmpty(), "a cancelled meteor pushed the vessel: " + drone.impulses);
                    helper.assertTrue(area.dug() == 0 && area.count(Blocks.STONE, FLOOR, FLOOR + 40) == 0,
                            "a cancelled meteor changed the world: " + area.dug());
                    helper.assertTrue(shown(area).isEmpty(), "a block of a cancelled meteor is still shown");
                    area.space.vessels().remove(vessel[0]);
                    area.close();
                }))
                .thenSucceed();
    }

    /** Beaucoup de cratères qui attendent la même place : un seul est retenté par tick. */
    @GameTest(template = "empty", batch = "meteorWaiting", timeoutTicks = 900)
    public static void waitingCratersAreRetriedOneAtATime(GameTestHelper helper) {
        Area area = new Area(helper, 16);
        Meteor[] meteor = new Meteor[12];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    Settings.hold(SpaceConfig.METEOR_CRATER_BLOCKS_PER_TICK, 1);
                    Settings.hold(SpaceConfig.METEOR_MAX_ACTIVE, 32);
                    Settings.hold(SpaceConfig.METEOR_MAX_PER_AREA, 32);
                }))
                .thenIdle(3)
                .thenExecute(step(area, () -> {
                    for (int i = 0; i < meteor.length; i++) {
                        meteor[i] = area.spawn(meteor(area.at(0, 30, 0), new Vec3d(0, -60, 0), 2000));
                    }
                }))
                .thenWaitUntil(until(() -> {
                    for (Meteor each : meteor) {
                        landed(helper, each);
                    }
                }))
                .thenExecute(step(area, () -> {
                    long waiting = java.util.Arrays.stream(meteor).filter(each -> each.craterJob().isEmpty()
                            && each.craterFailure().isEmpty()).count();
                    helper.assertTrue(waiting >= 10, waiting + " craters wait for the place");
                    SpaceServer.get().resetMeteorMeasures();
                }))
                .thenIdle(60)
                .thenExecute(step(area, () -> {
                    int most = SpaceServer.get().meteorRetriesInOneTick();
                    helper.assertTrue(most == 1, most + " waiting craters retried in one tick");
                    area.meteors.clear();
                    java.util.Arrays.stream(meteor).forEach(each -> each.craterJob().ifPresent(StructureJob::cancel));
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(java.util.Arrays.stream(meteor)
                        .flatMap(each -> each.craterJob().stream())
                        .allMatch(job -> job.state() == StructureJob.State.CANCELLED), "a crater job is still running")))
                .thenExecute(step(area, area::close))
                .thenSucceed();
    }

    // Les bornes

    @GameTest(template = "empty", batch = "meteorUnloaded", timeoutTicks = 900)
    public static void aMeteorOnAnUnloadedChunkIsAbandonedAndCounted(GameTestHelper helper) {
        Area area = new Area(helper, 8);
        Meteor[] meteor = new Meteor[1];
        long[] before = new long[1];
        ready(helper, area)
                .thenExecute(step(area, () -> area.air(0, 0)))
                .thenIdle(2)
                .thenExecute(step(area, () -> {
                    before[0] = area.meteors.count(Meteor.State.ABANDONED);
                    // Haut et droit : le monde d'essai a sa graine du jour, un relief ne doit pas l'arrêter avant.
                    meteor[0] = area.spawn(meteor(area.at(0, HIGH, 0), new Vec3d(80, 0, 0), 100).trajectory(STRAIGHT)
                            .block("minecraft:stone"));
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    Vec3d at = meteor[0].position();
                    helper.assertTrue(meteor[0].state() == Meteor.State.ABANDONED, "it ended " + meteor[0].state());
                    helper.assertTrue(area.meteors.count(Meteor.State.ABANDONED) == before[0] + 1, "not counted");
                    helper.assertTrue(at.x() > area.x + 30 && at.x() < area.x + 400, "abandoned at " + at);
                    // La météorite n'a rien chargé devant elle.
                    int ahead = (BlockPos.containing(at.x() + 8, at.y(), at.z()).getX() >> 4) + 1;
                    helper.assertTrue(area.level.getChunkSource().getChunkNow(ahead, area.z >> 4) == null,
                            "the chunk ahead was loaded");
                    helper.assertTrue(shown(area).isEmpty(), "its block stayed");
                    // Et elle ne peut pas partir sous le haut du monde d'un chunk absent.
                    refused(helper, SpaceRefusedException.UNREACHABLE, () -> area.spawn(
                            meteor(area.at(5_000, 10, 0), Vec3d.ZERO, 100)));
                    area.close();
                }))
                .thenSucceed();
    }

    /**
     * Un mod qui déclare son quota ne prend pas sur les météorites des autres ; {@code meteors.maxActive} à 0 arrête
     * tout de même tout le monde.
     */
    @GameTest(template = "empty", batch = "meteorQuota", timeoutTicks = 600)
    public static void aModHasItsOwnQuota(GameTestHelper helper) {
        Area area = new Area(helper, 17);
        ready(helper, area)
                .thenExecute(step(area, () -> Settings.hold(SpaceConfig.METEOR_MAX_ACTIVE, 1)))
                .thenIdle(3)
                .thenExecute(step(area, () -> {
                    area.spawn(meteor(area.at(0, 300, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT));
                    refused(helper, SpaceRefusedException.LIMIT_REACHED, () -> area.spawn(
                            meteor(area.at(2_000, 300, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT)));
                    for (int i = 0; i < 2; i++) {
                        area.spawn(MeteorSpec.builder(QUOTA, area.at(4_000 + 2_000 * i, 300, 0), Vec3d.ZERO, 100, 0.5)
                                .trajectory(STRAIGHT));
                    }
                    refused(helper, SpaceRefusedException.LIMIT_REACHED, () -> area.spawn(
                            MeteorSpec.builder(QUOTA, area.at(8_000, 300, 0), Vec3d.ZERO, 100, 0.5).trajectory(STRAIGHT)));
                    area.meteors.clear();
                    Settings.hold(SpaceConfig.METEOR_MAX_ACTIVE, 0);
                }))
                .thenIdle(3)
                .thenExecute(step(area, () -> {
                    refused(helper, SpaceRefusedException.LIMIT_REACHED, () -> area.spawn(
                            MeteorSpec.builder(QUOTA, area.at(0, 300, 0), Vec3d.ZERO, 100, 0.5).trajectory(STRAIGHT)));
                    Settings.release(SpaceConfig.METEOR_MAX_ACTIVE);
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorLimits", timeoutTicks = 600)
    public static void theLimitsAreEnforced(GameTestHelper helper) {
        Area area = new Area(helper, 9);
        ready(helper, area)
                .thenExecute(step(area, () -> Settings.hold(SpaceConfig.METEOR_MAX_ACTIVE, 2)))
                .thenIdle(3)
                .thenExecute(step(area, () -> {
                    // Au-dessus du monde : aucun chunk n'est demandé, et la loi droite à vitesse nulle les laisse là.
                    area.spawn(meteor(area.at(0, 300, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT));
                    area.spawn(meteor(area.at(2_000, 300, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT));
                    refused(helper, SpaceRefusedException.LIMIT_REACHED, () -> area.spawn(
                            meteor(area.at(4_000, 300, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT)));
                    helper.assertTrue(area.meteors.active().size() == 2, area.meteors.active().size() + " in flight");
                    area.meteors.clear();
                    Settings.release(SpaceConfig.METEOR_MAX_ACTIVE);
                    Settings.hold(SpaceConfig.METEOR_MAX_PER_AREA, 1);
                }))
                .thenIdle(3)
                .thenExecute(step(area, () -> {
                    helper.assertTrue(area.meteors.active().isEmpty(), "not cleared");
                    area.spawn(meteor(area.at(0, 300, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT));
                    refused(helper, SpaceRefusedException.LIMIT_REACHED, () -> area.spawn(
                            meteor(area.at(100, 300, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT)));
                    area.spawn(meteor(area.at(2_000, 300, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT));
                    helper.assertTrue(area.meteors.active().size() == 2, area.meteors.active().size() + " in flight");
                    // Ce qui ne se décrit pas est refusé avant de voler.
                    invalid(helper, () -> area.spawn(meteor(area.at(4_000, 300, 0), new Vec3d(1e6, 0, 0), 100)));
                    invalid(helper, () -> area.spawn(meteor(area.at(4_000, 300, 0), Vec3d.ZERO, 100)
                            .block("nothing:at_all")));
                    invalid(helper, () -> area.spawn(meteor(area.at(4_000, 300, 0), Vec3d.ZERO, 100)
                            .resource("nothing:at_all", 1)));
                    invalid(helper, () -> area.spawn(meteor(area.at(4_000, 300, 0), Vec3d.ZERO, 100)
                            .particle("nothing:at_all", 1)));
                    invalid(helper, () -> area.spawn(meteor(area.at(4_000, 300, 0), Vec3d.ZERO, 100)
                            .trajectory(new Id(EriniumSpace.ID, "nothing"))));
                    invalid(helper, () -> area.spawn(meteor(area.at(4_000, 300, 0), Vec3d.ZERO, 100)
                            .crater(new Id(EriniumSpace.ID, "nothing"))));
                    area.close();
                }))
                .thenSucceed();
    }

    private static void refused(GameTestHelper helper, Id reason, Runnable action) {
        try {
            action.run();
        } catch (SpaceRefusedException e) {
            helper.assertTrue(e.reason().equals(reason), "refused with " + e.reason() + ": " + e.getMessage());
            return;
        }
        helper.fail("not refused (" + reason + ")");
    }

    private static void invalid(GameTestHelper helper, Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            return;
        }
        helper.fail("accepted what cannot be flown");
    }

    @GameTest(template = "empty", batch = "meteorUnload", timeoutTicks = 900)
    public static void unloadingTheWorldCancelsItsMeteors(GameTestHelper helper) {
        Settings.reset();
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        space.meteors().clear();
        ResourceKey<Level> key = Worlds.key("test_meteor_world");
        @SuppressWarnings("unchecked")
        CompletableFuture<ServerLevel>[] world = new CompletableFuture[1];
        Meteor[] meteor = new Meteor[1];
        long[] before = new long[1];
        helper.startSequence()
                .thenExecute(() -> world[0] = space.dimensions().create(key, Worlds.stem(helper.getLevel().getServer(),
                        new net.minecraft.resources.ResourceLocation(EriniumSpace.ID, "test_sky")), 5L))
                .thenWaitUntil(until(() -> helper.assertTrue(world[0].isDone(), "the world is not created yet")))
                .thenExecute(() -> {
                    before[0] = space.meteors().count(Meteor.State.CANCELLED);
                    meteor[0] = space.meteors().spawn(world[0].join(), MeteorSpec.builder(KIND, new Vec3d(8, 500, 8),
                            Vec3d.ZERO, 100, 0.5).trajectory(STRAIGHT).build());
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue((meteor[0].state() == Meteor.State.ENTERING
                            || meteor[0].state() == Meteor.State.FALLING) && meteor[0].age() > 0,
                            "not flying: " + meteor[0].state() + " " + meteor[0].age());
                    space.dimensions().unload(key);
                })
                .thenWaitUntil(until(() -> helper.assertTrue(helper.getLevel().getServer().getLevel(key) == null,
                        "still open")))
                .thenExecute(() -> {
                    helper.assertTrue(meteor[0].state() == Meteor.State.CANCELLED, "it is " + meteor[0].state());
                    helper.assertTrue(space.meteors().active().isEmpty(), "still in flight");
                    helper.assertTrue(space.meteors().count(Meteor.State.CANCELLED) == before[0] + 1, "not counted");
                    // Gardée consultable, elle ne garde pas le monde fermé en mémoire.
                    helper.assertTrue(space.meteors().get(meteor[0].id()).isPresent(), "forgotten at once");
                    int holding = SpaceServer.get().meteorsHolding(world[0].join());
                    helper.assertTrue(holding == 0, holding + " meteors still hold the closed world");
                    space.dimensions().remove(key);
                })
                .thenIdle(3)
                .thenSucceed();
    }

    // Les engins

    @GameTest(template = "empty", batch = "meteorCraft", timeoutTicks = 900)
    public static void aVesselHitReceivesAnImpulseNotDamage(GameTestHelper helper) {
        listen();
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 90);
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        space.meteors().clear();
        boolean engine = AxionBridge.ready();
        Meteor[] meteor = new Meteor[1];
        double[] speed = new double[1];
        // AxionEngine ne simule pas un engin loin de tout joueur (R-612) : il en faut un à côté.
        ServerPlayer[] witness = new ServerPlayer[1];
        helper.startSequence()
                .thenWaitUntil(until(site::loaded))
                .thenExecute(() -> {
                    site.land(engine ? TestDeclarations.CRAFT : TestDeclarations.LASTING);
                    Vec3d near = site.at(0).position();
                    witness[0] = TestPlayers.connected(helper);
                    witness[0].setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    witness[0].getAbilities().flying = true;
                    witness[0].teleportTo(site.level, near.x(), near.y() + 4, near.z() + 8, 180, 0);
                })
                .thenWaitUntil(until(() -> {
                    VesselBody body = site.vessels.bodyOf(site.id).orElse(null);
                    helper.assertTrue(body != null, "no body yet");
                    helper.assertTrue(!engine || body instanceof PilotableBody pilot && !pilot.seats().isEmpty(),
                            "no craft yet");
                }))
                // Le temps de se poser.
                .thenIdle(40)
                .thenExecute(() -> {
                    VesselBody body = site.vessels.bodyOf(site.id).orElseThrow();
                    if (engine) {
                        ((PilotableBody) body).setMotion(Vec3d.ZERO, Vec3d.ZERO);
                    }
                    Vec3d at = body.location().position();
                    meteor[0] = space.meteors().spawn(site.level, MeteorSpec.builder(KIND,
                            new Vec3d(at.x() - 12, at.y() + 0.5, at.z()), new Vec3d(30, 0, 0), 500, 0.5)
                            .trajectory(STRAIGHT).build());
                })
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecuteFor(10, () -> {
                    if (engine) {
                        speed[0] = Math.max(speed[0], ((PilotableBody) site.vessels.bodyOf(site.id).orElseThrow())
                                .velocity().x());
                    }
                })
                .thenExecute(() -> {
                    MeteorVehicleHitEvent hit = HITS.get(meteor[0].id());
                    helper.assertTrue(hit != null && hit.vessel().equals(site.id), "no hit: " + meteor[0].state() + " at "
                            + meteor[0].position());
                    helper.assertTrue(Math.abs(hit.impulse().x() - 15_000) < 1, "impulse " + hit.impulse());
                    helper.assertTrue(meteor[0].state() == Meteor.State.IMPACTED, "it ended " + meteor[0].state());
                    helper.assertTrue(site.vessels.bodyOf(site.id).isPresent(), "the vessel was destroyed");
                    EriniumSpace.LOGGER.info("[meteor] craft hit ({}): the craft reached {} m/s", engine ? "AxionEngine"
                            : "mod body", speed[0]);
                    helper.assertTrue(!engine || speed[0] > 0.1, "the craft was not pushed: " + speed[0]);
                    helper.getLevel().getServer().getPlayerList().remove(witness[0]);
                    site.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorModBody", timeoutTicks = 900)
    public static void aModBodyReceivesTheImpulse(GameTestHelper helper) {
        Area area = new Area(helper, 10);
        UUID[] vessel = new UUID[1];
        Meteor[] meteor = new Meteor[1];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    Settings.hold(SpaceConfig.METEOR_IMPULSE_EFFICIENCY, 0.5);
                    Id home = new Id(EriniumSpace.ID, "home");
                    vessel[0] = area.space.vessels().request(TestDrone.TYPE).at(Destination.orbit(home)).create().id();
                    area.space.vessels().land(vessel[0], home, fr.eriniumgroup.space.core.bodies.Surface.MAIN,
                            new WorldPos(OVERWORLD, new Vec3d(area.x + 0.5, FLOOR, area.z + 0.5), Quat.IDENTITY));
                }))
                .thenWaitUntil(until(() -> helper.assertTrue(area.space.vessels().bodyOf(vessel[0]).isPresent(),
                        "no body yet")))
                .thenExecute(step(area, () -> meteor[0] = area.spawn(
                        meteor(area.at(0.5, 20, 0.5), new Vec3d(0, -40, 0), 200).trajectory(STRAIGHT))))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    TestDrone drone = TestDrone.CRAFTS.get(vessel[0]);
                    helper.assertTrue(drone.impulses.size() == 1, drone.impulses.size() + " impulses");
                    Vec3d impulse = drone.impulses.get(0);
                    helper.assertTrue(Math.abs(impulse.y() + 4_000) < 1 && impulse.x() == 0, "impulse " + impulse);
                    helper.assertTrue(meteor[0].state() == Meteor.State.IMPACTED && meteor[0].craterJob().isEmpty()
                            && area.dug() == 0, "a meteor stopped by a vessel dug the ground");
                    area.space.vessels().remove(vessel[0]);
                    area.close();
                }))
                .thenSucceed();
    }

    // Ce qu'elles font aux engins et aux constructions

    /** Sept engins de front, traversés en un seul tick : touchés du plus proche au plus lointain, et le premier seul s'il l'arrête. */
    @GameTest(template = "empty", batch = "meteorNearest", timeoutTicks = 900)
    public static void theNearestCraftIsHitFirst(GameTestHelper helper) {
        Area area = new Area(helper, 40);
        List<UUID> row = new ArrayList<>();
        Meteor[] meteor = new Meteor[3];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    Settings.hold(SpaceConfig.METEOR_CRAFT_HIT_RADIUS, 1);
                    for (int i = 0; i < 7; i++) {
                        row.add(area.craft(area.at(-12 + 4 * i, 20, 0)));
                    }
                }))
                .thenWaitUntil(until(area::embodied))
                .thenExecute(step(area, () -> {
                    // Quarante blocs par tick, d'un bout de la file à l'autre.
                    for (int i = 0; i < 2; i++) {
                        meteor[i] = area.spawn(meteor(area.at(i == 0 ? -20 : 20, 20, 0), new Vec3d(i == 0 ? 800 : -800, 0, 0),
                                100).trajectory(STRAIGHT).crater(MeteorSpec.NO_CRATER));
                    }
                    THROUGH.add(meteor[0].id());
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[1])))
                .thenExecute(step(area, () -> {
                    helper.assertTrue(row.equals(TOUCHED.get(meteor[0].id())), "hit in the order "
                            + TOUCHED.get(meteor[0].id()).stream().map(row::indexOf).toList());
                    helper.assertTrue(List.of(row.get(6)).equals(TOUCHED.get(meteor[1].id())), "the one that stops hit "
                            + TOUCHED.get(meteor[1].id()).stream().map(row::indexOf).toList());
                    // À zéro, plus aucun engin n'est touché.
                    Settings.hold(SpaceConfig.METEOR_CRAFT_HIT_RADIUS, 0);
                    meteor[2] = area.spawn(meteor(area.at(-20, 20, 0), new Vec3d(800, 0, 0), 100).trajectory(STRAIGHT));
                }))
                .thenIdle(3)
                .thenExecute(step(area, () -> {
                    helper.assertTrue(meteor[2].position().x() > area.x + 20, "it did not fly: " + meteor[2].position());
                    helper.assertTrue(!TOUCHED.containsKey(meteor[2].id()), "hit with craftHitRadius at 0");
                    area.close();
                }))
                .thenSucceed();
    }

    /**
     * Un engin fait septante blocs en un tick, devant des météorites immobiles : toutes le touchent. Le même déplacement sans la
     * vitesse qui va avec est un saut, et n'en touche aucune.
     */
    @GameTest(template = "empty", batch = "meteorFastCraft", timeoutTicks = 900)
    public static void aFastCraftIsNotMissed(GameTestHelper helper) {
        Area area = new Area(helper, 41);
        UUID[] craft = new UUID[1];
        List<Meteor> line = new ArrayList<>();
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    Settings.hold(SpaceConfig.METEOR_MAX_ACTIVE, 32);
                    Settings.hold(SpaceConfig.METEOR_MAX_PER_AREA, 32);
                    craft[0] = area.craft(area.at(-30, 20, 0));
                }))
                .thenWaitUntil(until(area::embodied))
                .thenExecute(step(area, () -> {
                    for (int i = 0; i < 5; i++) {
                        line.add(area.spawn(meteor(area.at(-19 + 12 * i, 23, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT)));
                    }
                }))
                .thenIdle(2)
                .thenExecute(step(area, () -> {
                    helper.assertTrue(line.stream().noneMatch(each -> TOUCHED.containsKey(each.id())), "hit at once");
                    TestDrone drone = TestDrone.CRAFTS.get(craft[0]);
                    drone.velocity = new Vec3d(70 / 0.05 * TestDrone.FACTOR, 0, 0);
                    drone.step();
                }))
                .thenIdle(1)
                .thenExecute(step(area, () -> {
                    TestDrone drone = TestDrone.CRAFTS.get(craft[0]);
                    helper.assertTrue(Math.abs(drone.location.position().x() - area.x - 40) < 1e-6, "the craft is at "
                            + drone.location.position());
                    long missed = line.stream().filter(each -> !TOUCHED.containsKey(each.id())).count();
                    helper.assertTrue(missed == 0, missed + " meteors out of 5 missed");
                    // La vitesse qui compte est celle de l'un vu de l'autre : mille quatre cents mètres par seconde.
                    double energy = HITS.get(line.get(0).id()).energy();
                    helper.assertTrue(Math.abs(energy - 0.5 * 100 * 1400 * 1400) < 1, "energy " + energy);
                    line.clear();
                    drone.velocity = Vec3d.ZERO;
                    for (int i = 0; i < 5; i++) {
                        line.add(area.spawn(meteor(area.at(-19 + 12 * i, 23, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT)));
                    }
                }))
                .thenIdle(2)
                .thenExecute(step(area, () -> TestDrone.CRAFTS.get(craft[0]).location = new WorldPos(OVERWORLD,
                        area.at(-30, 20, 0), Quat.IDENTITY)))
                .thenIdle(2)
                .thenExecute(step(area, () -> {
                    helper.assertTrue(line.stream().noneMatch(each -> TOUCHED.containsKey(each.id())), "a jump hit meteors");
                    area.close();
                }))
                .thenSucceed();
    }

    /** La forme qu'un mod donne à son engin remplace la boule du réglage, et la météorite y a sa taille. */
    @GameTest(template = "empty", batch = "meteorShape", timeoutTicks = 900)
    public static void aCraftIsHitByItsOwnShape(GameTestHelper helper) {
        Area area = new Area(helper, 42);
        UUID[] craft = new UUID[1];
        Meteor[] meteor = new Meteor[2];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    craft[0] = area.craft(area.at(0, 20, 0));
                    IntegrityGameTests.profile(area.space, Ref.vessel(craft[0]), PhysicalProfile.builder()
                            .shape(SpaceShapes.box(new Vec3d(10, 0.5, 0.5))).build());
                }))
                .thenWaitUntil(until(area::embodied))
                .thenExecute(step(area, () -> {
                    // Au bout de ses ailes, à huit blocs du milieu ; puis à deux blocs sur le côté, dans la boule du réglage.
                    meteor[0] = area.spawn(meteor(area.at(8, 30, 0.9), new Vec3d(0, -100, 0), 100).trajectory(STRAIGHT)
                            .crater(MeteorSpec.NO_CRATER));
                    meteor[1] = area.spawn(meteor(area.at(0, 30, 2), new Vec3d(0, -100, 0), 100).trajectory(STRAIGHT)
                            .crater(MeteorSpec.NO_CRATER));
                }))
                .thenWaitUntil(until(() -> {
                    landed(helper, meteor[0]);
                    landed(helper, meteor[1]);
                }))
                .thenExecute(step(area, () -> {
                    MeteorVehicleHitEvent hit = HITS.get(meteor[0].id());
                    helper.assertTrue(hit != null, "a meteor half a block wide went through the wing");
                    helper.assertTrue(hit.point().minus(area.at(8, 20.5, 0.5)).length() < 0.3, "touched at "
                            + hit.point().minus(area.at(0, 20, 0)));
                    helper.assertTrue(!HITS.containsKey(meteor[1].id()), "a meteor beside the wing touched it");
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorEnergy", timeoutTicks = 900)
    public static void aMeteorHurtsByItsEnergy(GameTestHelper helper) {
        Area area = new Area(helper, 43);
        Ref[] craft = new Ref[1];
        Meteor[] meteor = new Meteor[1];
        damaged(helper, area, craft)
                // Cinquante tonnes à quarante mètres par seconde : quarante mégajoules.
                .thenExecute(step(area, () -> meteor[0] = heavy(area)))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    MeteorVehicleHitEvent hit = HITS.get(meteor[0].id());
                    helper.assertTrue(Math.abs(hit.energy() - 4e7) < 1 && Math.abs(hit.damagePoints() - 40) < 1e-6,
                            "the event said " + hit.energy() + " J and " + hit.damagePoints() + " points");
                    area.points(craft[0], 60, "after 40 MJ");
                    Settings.hold(SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE, 0.5);
                    meteor[0] = heavy(area);
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    area.points(craft[0], 40, "after 40 MJ at half a point each");
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorEventDamage", timeoutTicks = 900)
    public static void theEventChangesTheDamage(GameTestHelper helper) {
        Area area = new Area(helper, 44);
        Ref[] craft = new Ref[1];
        Meteor[] meteor = new Meteor[1];
        damaged(helper, area, craft)
                .thenExecute(step(area, () -> {
                    meteor[0] = heavy(area);
                    POINTS.put(meteor[0].id(), 7.0);
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    area.points(craft[0], 93, "a listener said 7");
                    Settings.hold(SpaceConfig.METEOR_CRAFT_DAMAGE, false);
                    meteor[0] = heavy(area);
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    MeteorVehicleHitEvent hit = HITS.get(meteor[0].id());
                    helper.assertTrue(hit.damagePoints() == 0 && hit.energy() > 3e7, "the event said " + hit.energy()
                            + " J and " + hit.damagePoints() + " points");
                    area.points(craft[0], 93, "meteors.craftDamage is off");
                    meteor[0] = heavy(area);
                    POINTS.put(meteor[0].id(), 3.0);
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    area.points(craft[0], 90, "off, and a listener said 3");
                    invalid(helper, () -> HITS.get(meteor[0].id()).setDamagePoints(-1));
                    invalid(helper, () -> HITS.get(meteor[0].id()).setDamagePoints(Double.NaN));
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorCancelledHit", timeoutTicks = 900)
    public static void aCancelledHitHurtsNothing(GameTestHelper helper) {
        Area area = new Area(helper, 45);
        Ref[] craft = new Ref[1];
        Meteor[] meteor = new Meteor[2];
        damaged(helper, area, craft)
                .thenExecute(step(area, () -> {
                    meteor[0] = heavy(area);
                    CANCELLED_HITS.add(meteor[0].id());
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    TestDrone drone = TestDrone.CRAFTS.get(UUID.fromString(craft[0].key()));
                    helper.assertTrue(HITS.containsKey(meteor[0].id()), "the event was not told");
                    area.points(craft[0], 100, "a cancelled hit");
                    helper.assertTrue(drone.impulses.isEmpty(), "a cancelled hit pushed: " + drone.impulses);
                    helper.assertTrue(IMPACTS.containsKey(meteor[0].id()), "it did not go on to the ground");
                    // Le témoin : la même, acceptée.
                    meteor[1] = heavy(area);
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[1])))
                .thenExecute(step(area, () -> {
                    area.points(craft[0], 60, "the same one, accepted");
                    area.close();
                }))
                .thenSucceed();
    }

    /** Une construction dont un mod a déclaré les points perd les siens au choc contre un de ses blocs. */
    @GameTest(template = "empty", batch = "meteorStation", timeoutTicks = 900)
    public static void aMeteorHurtsADeclaredStation(GameTestHelper helper) {
        Area area = new Area(helper, 46);
        Ref[] station = new Ref[2];
        Meteor[] meteor = new Meteor[1];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    station[0] = Ref.region(area.protect(new Box(area.x - 5, FLOOR - 4, area.z - 5, area.x + 5, FLOOR + 4,
                            area.z + 5)).id());
                    station[1] = Ref.region(area.protect(new Box(area.x + 8, FLOOR - 4, area.z - 5, area.x + 14, FLOOR + 4,
                            area.z + 5)).id());
                    for (Ref each : station) {
                        IntegrityGameTests.dress(area.space, each, IntegrityGameTests.plain(100));
                    }
                    meteor[0] = heavy(area);
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    area.points(station[0], 60, "the station under the meteor");
                    area.points(station[1], 100, "the one beside");
                    Settings.hold(SpaceConfig.METEOR_CRAFT_DAMAGE, false);
                    meteor[0] = heavy(area);
                }))
                .thenWaitUntil(until(() -> landed(helper, meteor[0])))
                .thenExecute(step(area, () -> {
                    area.points(station[0], 60, "meteors.craftDamage is off");
                    for (Ref each : station) {
                        IntegrityGameTests.dress(area.space, each, null);
                    }
                    area.close();
                }))
                .thenSucceed();
    }

    /** Un engin de mod de cent points au milieu de la dalle. */
    private static GameTestSequence damaged(GameTestHelper helper, Area area, Ref[] craft) {
        return ready(helper, area)
                .thenExecute(step(area, () -> {
                    craft[0] = Ref.vessel(area.craft(area.at(0.5, 10, 0.5)));
                    IntegrityGameTests.dress(area.space, craft[0], IntegrityGameTests.plain(100));
                }))
                .thenWaitUntil(until(area::embodied));
    }

    /** Cinquante tonnes qui tombent sur le milieu à quarante mètres par seconde, sans cratère. */
    private static Meteor heavy(Area area) {
        return area.spawn(meteor(area.at(0.5, 20, 0.5), new Vec3d(0, -40, 0), 50_000).trajectory(STRAIGHT)
                .crater(MeteorSpec.NO_CRATER));
    }

    // Les mods

    @GameTest(template = "empty", batch = "meteorOwnLaws", timeoutTicks = 900)
    public static void aModDeclaresItsOwnMeteor(GameTestHelper helper) {
        Area area = new Area(helper, 11);
        Meteor[] meteor = new Meteor[2];
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    area.protect(new Box(area.x + 8, FLOOR - 2, area.z - 2, area.x + 12, FLOOR + 2, area.z + 2));
                    meteor[0] = area.spawn(meteor(area.at(-6.5, 20, 0.5), new Vec3d(0, -40, 0), 100).trajectory(STRAIGHT)
                            .crater(BEACON));
                    meteor[1] = area.spawn(meteor(area.at(10.5, 20, 0.5), new Vec3d(0, -40, 0), 100).trajectory(STRAIGHT)
                            .crater(BEACON));
                }))
                .thenWaitUntil(until(() -> {
                    done(helper, meteor[0]);
                    landed(helper, meteor[1]);
                }))
                .thenIdle(20)
                .thenExecute(step(area, () -> {
                    BlockPos struck = new BlockPos(area.x - 7, FLOOR - 1, area.z);
                    helper.assertTrue(area.level.getBlockState(struck).is(Blocks.GOLD_BLOCK)
                            && area.level.getBlockState(struck.above()).is(Blocks.DIAMOND_BLOCK), "not the beacon: "
                                    + area.level.getBlockState(struck));
                    helper.assertTrue(meteor[1].craterJob().isEmpty() && meteor[1].refusedCells() == 2,
                            "a law went through a region: " + meteor[1].refusedCells());
                    helper.assertTrue(area.count(Blocks.GOLD_BLOCK, FLOOR - DEPTH, FLOOR + 5) == 1, "gold in the region");
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorScenario", timeoutTicks = 900)
    public static void aMeteorEventFromTheScenarioFires(GameTestHelper helper) {
        Area area = new Area(helper, 12);
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    area.space.events().stopScenario(STORM_SCENARIO);
                    area.space.events().active().stream().filter(e -> e.type().equals(STORM)).map(SpaceEvent::id).toList()
                            .forEach(area.space.events()::end);
                    stormMeteor = null;
                    stormEntry = area.at(0, 300, 0);
                    area.space.events().startScenario(STORM_SCENARIO);
                }))
                .thenWaitUntil(until(() -> {
                    helper.assertTrue(stormMeteor != null, "the event has not fired");
                    helper.assertTrue(area.meteors.get(stormMeteor).isPresent(), "no meteor");
                }))
                .thenExecute(step(area, () -> {
                    area.space.events().stopScenario(STORM_SCENARIO);
                    area.space.events().active().stream().filter(e -> e.type().equals(STORM)).map(SpaceEvent::id).toList()
                            .forEach(area.space.events()::end);
                    area.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "meteorCommand", timeoutTicks = 600)
    public static void aClientCannotSpawnAMeteor(GameTestHelper helper) {
        Area area = new Area(helper, 13);
        ready(helper, area)
                .thenExecute(step(area, () -> {
                    MinecraftServer server = area.level.getServer();
                    String spawn = "space meteor spawn " + area.x + " " + (FLOOR + 300) + " " + area.z
                            + " 0 0 0 100 0.5 minecraft:stone";
                    ServerPlayer player = area.player();
                    helper.assertTrue(!server.getPlayerList().isOp(player.getGameProfile()), "the player is an operator");
                    CommandSourceStack asPlayer = player.createCommandSourceStack();
                    server.getCommands().performPrefixedCommand(asPlayer, spawn);
                    helper.assertTrue(area.meteors.active().isEmpty(), "a player made a meteor");
                    CommandSourceStack console = server.createCommandSourceStack();
                    server.getCommands().performPrefixedCommand(console, spawn);
                    helper.assertTrue(area.meteors.active().size() == 1, "the console cannot: "
                            + area.meteors.active().size());
                    server.getCommands().performPrefixedCommand(asPlayer, "space meteor clear");
                    helper.assertTrue(area.meteors.active().size() == 1, "a player cleared the meteors");
                    server.getCommands().performPrefixedCommand(console, "space meteor list");
                    server.getCommands().performPrefixedCommand(console, "space meteor clear");
                    helper.assertTrue(area.meteors.active().isEmpty(), "not cleared");
                    area.close();
                }))
                .thenSucceed();
    }

    // L'annonce

    private static void drain(ServerPlayer player, List<byte[]> meteors, long[] bytes) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
        channel.runPendingTasks();
        Object message;
        while ((message = channel.readOutbound()) != null) {
            if (message instanceof ClientboundCustomPayloadPacket payload) {
                Optional<byte[]> meteor = SpaceNetwork.meteor(payload.getIdentifier(), payload.getData());
                if (meteor.isPresent()) {
                    meteors.add(meteor.get());
                    bytes[0] += payload.getData().readableBytes();
                }
            }
        }
    }

    @GameTest(template = "empty", batch = "meteorAnnounce", timeoutTicks = 900)
    public static void theAnnouncementReachesThePlayersOfTheWorld(GameTestHelper helper) {
        Area area = new Area(helper, 14);
        ServerPlayer[] player = new ServerPlayer[1];
        Meteor[] meteor = new Meteor[1];
        ClientView client = new ClientView(bytes -> {
        }, () -> 0);
        List<byte[]> received = new ArrayList<>();
        long[] bytes = new long[2];
        int[] sizes = new int[2];
        ready(helper, area)
                .thenExecute(step(area, () -> player[0] = area.player()))
                .thenIdle(5)
                .thenExecute(step(area, () -> {
                    drain(player[0], new ArrayList<>(), new long[1]);
                    net.minecraft.nbt.CompoundTag data = new net.minecraft.nbt.CompoundTag();
                    data.putString("tail", "blue");
                    meteor[0] = area.spawn(meteor(area.at(0, 300, 0), new Vec3d(2, 0, 0), 100).trajectory(STRAIGHT)
                            .data(data));
                    drain(player[0], received, bytes);
                    helper.assertTrue(received.size() == 1, received.size() + " packets at the spawn");
                    sizes[0] = (int) bytes[0];
                    client.meteor(received.get(0));
                    MeteorView view = client.meteors().iterator().next();
                    helper.assertTrue(view.id().equals(meteor[0].id()) && view.kind().equals(KIND)
                            && view.dimension().equals(OVERWORLD) && view.data().getString("tail").equals("blue")
                            && view.position().equals(area.at(0, 300, 0)), "the client reads " + view);
                    received.clear();
                    bytes[0] = 0;
                }))
                .thenIdle(61)
                .thenExecute(step(area, () -> {
                    drain(player[0], received, bytes);
                    helper.assertTrue(received.size() == 3, received.size() + " positions in 61 ticks");
                    sizes[1] = (int) bytes[0] / 3;
                    received.forEach(client::meteor);
                    MeteorView view = client.meteors().iterator().next();
                    Vec3d foreseen = view.positionAt(area.level.getGameTime());
                    helper.assertTrue(foreseen.minus(meteor[0].position()).length() < 0.2, "the client foresees "
                            + foreseen + ", the meteor is at " + meteor[0].position());
                    received.clear();
                    meteor[0].cancel();
                    drain(player[0], received, bytes);
                    helper.assertTrue(received.size() == 1, "no goodbye");
                    client.meteor(received.get(0));
                    helper.assertTrue(client.meteors().isEmpty(), "still drawn");
                    EriniumSpace.LOGGER.info("[meteor] announcement: {} bytes when it appears, {} bytes per position every"
                            + " 20 ticks (custom payload data, per player)", sizes[0], sizes[1]);
                    received.clear();
                    Settings.hold(SpaceConfig.METEOR_ANNOUNCE, false);
                }))
                .thenIdle(3)
                .thenExecute(step(area, () -> {
                    drain(player[0], new ArrayList<>(), new long[1]);
                    meteor[0] = area.spawn(meteor(area.at(0, 300, 0), Vec3d.ZERO, 100).trajectory(STRAIGHT));
                }))
                .thenIdle(25)
                .thenExecute(step(area, () -> {
                    drain(player[0], received, bytes);
                    helper.assertTrue(received.isEmpty(), "announced although turned off: " + received.size());
                    area.close();
                }))
                .thenSucceed();
    }
}
