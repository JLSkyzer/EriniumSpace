package fr.eriniumgroup.space.example.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.RuntimeState;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.SeatResult;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorImpactEvent;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.ExampleConfig;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.content.ExampleContent;
import fr.eriniumgroup.space.example.server.Stations;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Ce que l'exemple fait de l'environnement, des zones, des volumes étanches et des événements, par les API publiques
 * seules. Chaque essai a son lot : ils changent ce que tous partagent (l'activité du soleil, des joueurs en ligne).
 */
@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class EnvironmentExampleGameTests {
    private static final String MOON = "eriniumspace_example:moon";
    private static final String CINDER = "eriniumspace_example:cinder";

    private EnvironmentExampleGameTests() {
    }

    private static boolean axionRuns() {
        return ModList.get().isLoaded("axion")
                && AxionApi.getIfReady().map(api -> api.state() != RuntimeState.DISABLED).orElse(false);
    }

    private static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    private static ServerLevel world(GameTestHelper helper, String dimension) {
        return helper.getLevel().getServer().getLevel(Ids.level(fr.eriniumgroup.space.core.Id.parse(dimension)));
    }

    /** Les chunks qu'un essai tient, rendus à la fin, et l'attente de leur chargement. */
    private static final class Held {
        private final ServerLevel level;
        private final List<ChunkPos> forced = new ArrayList<>();
        private final List<BlockPos> wanted = new ArrayList<>();
        private final Chunks.Await await;

        Held(GameTestHelper helper, ServerLevel level, BlockPos from, BlockPos to) {
            this.level = level;
            this.await = new Chunks.Await(helper);
            ChunkPos low = new ChunkPos(from);
            ChunkPos high = new ChunkPos(to);
            for (int x = low.x; x <= high.x; x++) {
                for (int z = low.z; z <= high.z; z++) {
                    if (level.setChunkForced(x, z, true)) {
                        forced.add(new ChunkPos(x, z));
                    }
                    wanted.add(new BlockPos(x * 16 + 8, from.getY(), z * 16 + 8));
                }
            }
        }

        void loaded() {
            await.until(level, wanted);
        }

        void release() {
            forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
        }
    }

    /** Un joueur en survie, sans pesanteur pour qu'il reste où on le met. */
    private static ServerPlayer player(GameTestHelper helper, ServerLevel level, double x, double y, double z) {
        ServerPlayer player = TestPlayers.connected(helper);
        player.setGameMode(GameType.SURVIVAL);
        player.setNoGravity(true);
        player.teleportTo(level, x, y, z, 0, 0);
        return player;
    }

    private static void remove(ServerPlayer player) {
        player.server.getPlayerList().remove(player);
    }

    /** Les joueurs d'essais passés, restés en ligne : ils seraient pris pour ceux de cet essai. */
    private static void clearPlayers(MinecraftServer server) {
        List.copyOf(server.getPlayerList().getPlayers()).forEach(EnvironmentExampleGameTests::remove);
    }

    private static Pig pig(ServerLevel level, double x, double y, double z) {
        Pig pig = EntityType.PIG.create(level);
        pig.moveTo(x, y, z, 0, 0);
        pig.setPersistenceRequired();
        pig.setInvulnerable(true);
        level.addFreshEntity(pig);
        return pig;
    }

    private static double weight(net.minecraft.world.entity.LivingEntity entity) {
        return entity.getAttributeValue(ForgeMod.ENTITY_GRAVITY.get());
    }

    private static boolean sixth(double weight) {
        double luna = 0.08 * 1.62 / 9.81;
        return weight > 0.8 * luna && weight < 1.01 * luna;
    }

    @GameTest(template = "empty", batch = "envGravity", timeoutTicks = 600)
    public static void lunaHasLowGravityForThePlayer(GameTestHelper helper) {
        ServerLevel moon = world(helper, MOON);
        Held held = new Held(helper, moon, new BlockPos(384, 200, 384), new BlockPos(416, 200, 416));
        ServerPlayer player = player(helper, moon, 400.5, 200, 400.5);
        BlockPos above = new BlockPos(2000, 200, 2000);
        Held terra = new Held(helper, helper.getLevel(), above.offset(-16, 0, -16), above.offset(16, 0, 16));
        Pig[] pigs = new Pig[2];
        double[] from = new double[2];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    held.loaded();
                    terra.loaded();
                })
                .thenExecute(() -> {
                    pigs[0] = pig(moon, 404.5, 200, 404.5);
                    pigs[1] = pig(helper.getLevel(), above.getX() + 0.5, above.getY(), above.getZ() + 0.5);
                })
                // Un sixième de la pesanteur de Terra, un peu moins en montant : la loi en carré de la distance.
                .thenWaitUntil(() -> helper.assertTrue(sixth(weight(player)) && sixth(weight(pigs[0])),
                        "weights " + weight(player) + " and " + weight(pigs[0])))
                .thenExecute(() -> {
                    pigs[0].setPos(404.5, 200, 404.5);
                    pigs[1].setPos(above.getX() + 0.5, above.getY(), above.getZ() + 0.5);
                    pigs[0].setDeltaMovement(Vec3.ZERO);
                    pigs[1].setDeltaMovement(Vec3.ZERO);
                    from[0] = pigs[0].getY();
                    from[1] = pigs[1].getY();
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    double onMoon = from[0] - pigs[0].getY();
                    double onTerra = from[1] - pigs[1].getY();
                    EriniumSpaceExample.LOGGER.info("example: fall in 20 ticks, Luna {} blocks, Terra {} blocks",
                            onMoon, onTerra);
                    helper.assertTrue(onTerra > 5 && onMoon > 0.3 && onMoon < 0.3 * onTerra,
                            "Luna " + onMoon + " blocks, Terra " + onTerra);
                    pigs[0].discard();
                    pigs[1].discard();
                    remove(player);
                    held.release();
                    terra.release();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envAir", timeoutTicks = 600)
    public static void homeHasABreathableAirAndLunaHasNone(GameTestHelper helper) {
        ServerLevel moon = world(helper, MOON);
        Held held = new Held(helper, moon, new BlockPos(448, 200, 448), new BlockPos(480, 200, 480));
        BlockPos above = helper.absolutePos(new BlockPos(1, 2, 1));
        Pig[] pigs = new Pig[3];
        helper.startSequence()
                .thenWaitUntil(held::loaded)
                .thenExecute(() -> {
                    Environment terra = space(helper).environment().at(helper.getLevel(), above);
                    Environment luna = space(helper).environment().at(moon, new BlockPos(464, 120, 464));
                    helper.assertTrue(terra.pressure() > 90 && terra.composition()
                            .getOrDefault(fr.eriniumgroup.space.example.common.Air.OXYGEN, 0.0) > 0.2,
                            "Terra: " + terra);
                    helper.assertTrue(luna.pressure() == 0 && luna.composition().isEmpty(), "Luna: " + luna);
                    pigs[0] = pig(moon, 460.5, 120, 460.5);
                    pigs[1] = pig(moon, 468.5, 120, 468.5);
                    pigs[1].setItemSlot(EquipmentSlot.HEAD, new ItemStack(ExampleContent.SPACE_HELMET.get()));
                    pigs[2] = pig(helper.getLevel(), above.getX() + 0.5, above.getY(), above.getZ() + 0.5);
                    pigs[0].setNoGravity(true);
                    pigs[1].setNoGravity(true);
                })
                .thenIdle(80)
                .thenExecute(() -> {
                    helper.assertTrue(pigs[0].getAirSupply() < pigs[0].getMaxAirSupply() - 20,
                            "a pig on Luna breathes: " + pigs[0].getAirSupply());
                    helper.assertTrue(pigs[1].getAirSupply() == pigs[1].getMaxAirSupply(),
                            "the helmet does not give air: " + pigs[1].getAirSupply());
                    helper.assertTrue(pigs[2].getAirSupply() == pigs[2].getMaxAirSupply(),
                            "a pig on Terra does not breathe: " + pigs[2].getAirSupply());
                    for (Pig pig : pigs) {
                        pig.discard();
                    }
                    held.release();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envBelt", timeoutTicks = 900)
    public static void theRadiationBeltAccumulatesDoseAndTheSuitProtects(GameTestHelper helper) {
        SpaceService space = space(helper);
        ServerLevel stations = helper.getLevel().getServer().getLevel(Ids.SPACE_LEVEL);
        Region[] place = new Region[1];
        ServerPlayer[] players = new ServerPlayer[2];
        helper.startSequence()
                .thenExecute(() -> {
                    // Un lieu ancré à 12 km de Cinder, dans sa ceinture (9 à 30 km).
                    place[0] = space.regions().request(Ids.SITE).inSpace(Ids.SPACE, 1, 1)
                            .name(Label.literal("Belt probe"))
                            .anchor(new Anchor(Ref.body(Ids.id("cinder")), Motion.fixed(0, 12_000, 0))).create();
                    BlockPos dock = Stations.dock(place[0]);
                    for (int i = 0; i < 2; i++) {
                        players[i] = player(helper, stations, dock.getX() + 0.5 + i, dock.getY() + 1,
                                dock.getZ() + 0.5);
                    }
                    players[1].setItemSlot(EquipmentSlot.HEAD, new ItemStack(ExampleContent.SPACE_HELMET.get()));
                    for (ServerPlayer each : players) {
                        space.environment().setDose(each.getUUID(), 0);
                    }
                })
                .thenWaitUntil(() -> {
                    double radiation = space.environment().at(stations, players[0].blockPosition()).radiation();
                    // Un orage solaire qu'un autre essai, ou le temps accéléré, a laissé courir s'ajoute à la ceinture.
                    double expected = 3.6 + ExampleConfig.STORM_SIEVERTS_PER_HOUR.get()
                            * space.weather().solarActivity(Ids.id("sun"));
                    helper.assertTrue(Math.abs(radiation - expected) < 0.05,
                            "radiation in the belt " + radiation + " for " + expected);
                    helper.assertTrue(space.environment().dose(players[0].getUUID()) > 0.01,
                            "dose " + space.environment().dose(players[0].getUUID()));
                })
                .thenExecute(() -> {
                    double bare = space.environment().dose(players[0].getUUID());
                    double helmeted = space.environment().dose(players[1].getUUID());
                    EriniumSpaceExample.LOGGER.info("example: belt dose bare {} Sv, helmeted {} Sv", bare, helmeted);
                    // Le casque laisse passer un dixième ; les deux relevés ne tombent pas au même tick.
                    helper.assertTrue(helmeted > 0 && helmeted < 0.2 * bare, "bare " + bare + ", helmeted " + helmeted);
                    for (ServerPlayer each : players) {
                        space.environment().setDose(each.getUUID(), 0);
                        remove(each);
                    }
                    space.regions().remove(place[0].id());
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envHabitat", timeoutTicks = 2000)
    public static void theHabitatHoldsAirAndLeaksWhenBroken(GameTestHelper helper) {
        SpaceService space = space(helper);
        ServerLevel moon = world(helper, MOON);
        BlockPos inside = new BlockPos(640, 150, 640);
        BlockPos wall = inside.offset(2, 1, 1);
        Held held = new Held(helper, moon, inside.offset(-16, 0, -16), inside.offset(16, 0, 16));
        ServerPlayer[] player = new ServerPlayer[1];
        Zone[] volume = new Zone[1];
        helper.startSequence()
                .thenWaitUntil(held::loaded)
                .thenExecute(() -> {
                    for (BlockPos floor : BlockPos.betweenClosed(inside.offset(-3, -1, -3), inside.offset(3, -1, 3))) {
                        moon.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                    }
                    player[0] = player(helper, moon, inside.getX() + 0.5, inside.getY(), inside.getZ() + 0.5);
                    int before = space.volumes().volumes().size();
                    moon.getServer().getCommands().performPrefixedCommand(
                            player[0].createCommandSourceStack().withPermission(2), "space habitat");
                    helper.assertTrue(space.volumes().volumes().size() == before + 1, "no volume pressurized");
                    volume[0] = space.volumes().volumes().stream()
                            .filter(zone -> zone.anchor().around().key().equals(MOON)).findFirst().orElseThrow();
                })
                .thenWaitUntil(() -> {
                    double within = space.environment().at(moon, inside).pressure();
                    double outside = space.environment().at(moon, inside.above(8)).pressure();
                    helper.assertTrue(within > 100 && outside == 0, "inside " + within + ", outside " + outside);
                })
                .thenExecute(() -> moon.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState()))
                .thenWaitUntil(() -> helper.assertTrue(space.volumes().leaking(volume[0])
                        && space.environment().at(moon, inside).pressure() < 90,
                        "leaking " + space.volumes().leaking(volume[0]) + ", pressure "
                                + space.environment().at(moon, inside).pressure()))
                .thenExecute(() -> moon.setBlockAndUpdate(wall, Blocks.IRON_BLOCK.defaultBlockState()))
                .thenWaitUntil(() -> helper.assertTrue(!space.volumes().leaking(volume[0])
                        && space.environment().at(moon, inside).pressure() > 100,
                        "leaking " + space.volumes().leaking(volume[0]) + ", pressure "
                                + space.environment().at(moon, inside).pressure()))
                .thenExecute(() -> {
                    space.volumes().release(volume[0]);
                    for (BlockPos pos : BlockPos.betweenClosed(inside.offset(-3, -1, -3), inside.offset(3, 3, 3))) {
                        moon.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                    }
                    remove(player[0]);
                    held.release();
                })
                .thenSucceed();
    }

    /**
     * La nébuleuse est une zone du monde de vol donnée à AxionEngine : le skiff la lit par {@code view.environment()} et
     * y est freiné ; un skiff pareil hors d'elle file sans rien perdre.
     */
    @GameTest(template = "empty", batch = "envNebula", timeoutTicks = 1200)
    public static void theNebulaSlowsTheSkiff(GameTestHelper helper) {
        if (!axionRuns()) {
            helper.succeed();
            return;
        }
        ServerLevel flight = world(helper, "eriniumspace_example:flight");
        Held held = new Held(helper, flight, new BlockPos(-928, 128, -752), new BlockPos(-736, 128, -560));
        ServerPlayer[] players = new ServerPlayer[2];
        Assembly[] skiffs = new Assembly[2];
        double[] speed = new double[2];
        // L'un dans la nébuleuse (à 200 blocs de son centre), l'autre hors d'elle (à 300).
        Vec3[] at = {new Vec3(-900, 128, -700), new Vec3(-900, 128, -600)};
        helper.startSequence()
                .thenWaitUntil(held::loaded)
                // Un joueur assis dans chacun : sans joueur auprès de lui, AxionEngine suspend un engin.
                .thenExecute(() -> {
                    DefinitionRef skiff = new DefinitionRef(
                            ResourceLocation.fromNamespaceAndPath(EriniumSpaceExample.ID, "skiff"));
                    for (int i = 0; i < 2; i++) {
                        players[i] = player(helper, flight, at[i].x, at[i].y + 2, at[i].z + 4);
                        players[i].setGameMode(GameType.CREATIVE);
                        skiffs[i] = AxionApi.get().assemblies().spawn(flight, skiff, at[i], new Quaternionf());
                    }
                })
                // La zone est donnée à AxionEngine au relevé qui suit.
                .thenWaitUntil(() -> helper.assertTrue(skiffs[0].isValid() && !skiffs[0].seats().isEmpty()
                        && skiffs[0].massProperties().isPresent() && skiffs[1].isValid()
                        && !skiffs[1].seats().isEmpty() && skiffs[1].massProperties().isPresent(),
                        "not simulated yet"))
                .thenExecute(() -> {
                    for (int i = 0; i < 2; i++) {
                        helper.assertTrue(skiffs[i].seat("pilot", players[i]).status() == SeatResult.Status.SEATED,
                                "not seated");
                    }
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    skiffs[0].setLinearVelocity(new Vec3(100, 0, 0));
                    skiffs[1].setLinearVelocity(new Vec3(100, 0, 0));
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    speed[0] = skiffs[0].linearVelocity().length();
                    speed[1] = skiffs[1].linearVelocity().length();
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    double inside = speed[0] - skiffs[0].linearVelocity().length();
                    double outside = speed[1] - skiffs[1].linearVelocity().length();
                    EriniumSpaceExample.LOGGER.info("example: from {} and {} m/s, lost in 1 s: {} m/s in the nebula, "
                            + "{} m/s out of it", speed[0], speed[1], inside, outside);
                    helper.assertTrue(speed[1] > 90 && inside > 3 && Math.abs(outside) < 0.5,
                            "speeds " + speed[0] + " and " + speed[1] + ", lost in the nebula " + inside
                                    + ", out of it " + outside);
                    for (int i = 0; i < 2; i++) {
                        skiffs[i].remove();
                        remove(players[i]);
                    }
                    held.release();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envStorm", timeoutTicks = 7600)
    public static void theSolarStormRaisesTheRadiationOnlyWhenItsConditionHolds(GameTestHelper helper) {
        SpaceService space = space(helper);
        ServerLevel moon = world(helper, MOON);
        BlockPos there = new BlockPos(0, 100, 0);
        ServerPlayer[] player = new ServerPlayer[1];
        SpaceEvent[] shower = new SpaceEvent[1];
        double[] quiet = new double[1];
        helper.startSequence()
                // Un orage déjà lancé ne s'arrête pas (5 minutes au plus) : l'essai part d'un soleil calme.
                .thenWaitUntil(() -> helper.assertTrue(space.weather().solarActivity(Ids.id("sun")) == 0,
                        "a storm is still running"))
                .thenExecute(() -> {
                    clearPlayers(helper.getLevel().getServer());
                    player[0] = player(helper, helper.getLevel(), helper.absolutePos(BlockPos.ZERO).getX(), 100,
                            helper.absolutePos(BlockPos.ZERO).getZ());
                    // Une pluie sans cible : rien n'en tombe, mais elle court.
                    shower[0] = space.events().request(Ids.METEOR_SHOWER).data(new CompoundTag()).duration(600).start();
                    quiet[0] = space.environment().at(moon, there).radiation();
                    try {
                        space.events().request(Ids.SOLAR_STORM).duration(8).start();
                        helper.fail("a storm started during a meteor shower");
                    } catch (SpaceRefusedException refused) {
                        helper.assertTrue(space.weather().solarActivity(Ids.id("sun")) == 0, "the sun is stirred");
                    }
                })
                .thenIdle(15)
                .thenExecute(() -> {
                    double still = space.environment().at(moon, there).radiation();
                    helper.assertTrue(still == quiet[0], "radiation without a storm " + still + " from " + quiet[0]);
                    space.events().end(shower[0].id());
                    space.events().request(Ids.SOLAR_STORM).duration(8).start();
                    helper.assertTrue(space.weather().solarActivity(Ids.id("sun")) == 1, "the sun is quiet");
                })
                .thenWaitUntil(() -> {
                    double storm = space.environment().at(moon, there).radiation();
                    helper.assertTrue(storm > quiet[0] + 1.7, "radiation in the storm " + storm);
                })
                // L'orage fini, le soleil se calme et le rayonnement revient : les essais suivants partent de là.
                .thenWaitUntil(() -> helper.assertTrue(space.weather().solarActivity(Ids.id("sun")) == 0
                        && space.environment().at(moon, there).radiation() == quiet[0], "the storm has not passed"))
                .thenExecute(() -> remove(player[0]))
                .thenSucceed();
    }

    /** L'alerte, puis la pluie qu'elle enchaîne, creusent le sol de Cinder. */
    @GameTest(template = "empty", batch = "envMeteor", timeoutTicks = 2400)
    public static void aMeteorShowerDigsACraterOnCinder(GameTestHelper helper) {
        SpaceService space = space(helper);
        ServerLevel cinder = world(helper, CINDER);
        BlockPos centre = new BlockPos(-600, 100, -600);
        Held held = new Held(helper, cinder, centre.offset(-48, 0, -48), centre.offset(48, 0, 48));
        ServerPlayer[] player = new ServerPlayer[1];
        int[][] ground = new int[97][97];
        List<UUID> struck = new ArrayList<>();
        Consumer<MeteorImpactEvent> impacts = event -> {
            if (event.impact().meteor().spec().kind().equals(Ids.METEOR) && event.crater().isPresent()) {
                struck.add(event.impact().meteor().id());
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, MeteorImpactEvent.class, impacts);
        helper.startSequence()
                .thenWaitUntil(held::loaded)
                .thenExecute(() -> {
                    clearPlayers(helper.getLevel().getServer());
                    int top = cinder.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, centre.getX(), centre.getZ());
                    player[0] = player(helper, cinder, centre.getX() + 0.5, top + 1, centre.getZ() + 0.5);
                    columns(cinder, centre, ground);
                    space.events().request(Ids.METEOR_ALERT).duration(1).start();
                })
                .thenWaitUntil(() -> helper.assertTrue(space.events().active().stream()
                        .anyMatch(event -> event.type().equals(Ids.METEOR_SHOWER)), "no shower after the alert"))
                .thenWaitUntil(() -> {
                    int[][] now = new int[97][97];
                    columns(cinder, centre, now);
                    int lowered = 0;
                    for (int x = 0; x < 97; x++) {
                        for (int z = 0; z < 97; z++) {
                            lowered += now[x][z] < ground[x][z] ? 1 : 0;
                        }
                    }
                    helper.assertTrue(!struck.isEmpty() && lowered >= 5, "impacts " + struck.size() + ", columns dug "
                            + lowered + ", meteors in flight " + space.meteors().active().size());
                })
                .thenExecute(() -> {
                    EriniumSpaceExample.LOGGER.info("example: {} meteors struck Cinder, {} counted as impacted",
                            struck.size(), space.meteors().count(Meteor.State.IMPACTED));
                    space.events().active().stream().filter(event -> event.type().equals(Ids.METEOR_SHOWER))
                            .toList().forEach(event -> space.events().end(event.id()));
                    space.meteors().clear();
                    MinecraftForge.EVENT_BUS.unregister(impacts);
                    remove(player[0]);
                    held.release();
                })
                .thenSucceed();
    }

    private static void columns(ServerLevel level, BlockPos centre, int[][] into) {
        for (int x = 0; x < 97; x++) {
            for (int z = 0; z < 97; z++) {
                into[x][z] = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, centre.getX() - 48 + x,
                        centre.getZ() - 48 + z);
            }
        }
    }

    /** Sans AxionEngine, l'environnement, les zones et les événements tiennent tout seuls ; rien ne manque de bruit. */
    @GameTest(template = "empty", batch = "envNoAxion", timeoutTicks = 200)
    public static void theExampleStillWorksWithoutAxionEngine(GameTestHelper helper) {
        if (axionRuns()) {
            helper.succeed();
            return;
        }
        SpaceService space = space(helper);
        long zones = space.zones().all().stream()
                .filter(zone -> zone.type().equals(fr.eriniumgroup.space.api.environment.EnvironmentOverride.TYPE))
                .count();
        helper.assertTrue(zones >= 3, "data pack zones: " + zones);
        Pose belt = space.poseOf(new Anchor(Ref.body(Ids.id("cinder")), Motion.fixed(0, 12_000, 0)), space.time())
                .orElseThrow();
        double radiation = space.environment().at(belt).radiation();
        helper.assertTrue(Math.abs(radiation - 3.6) < 0.05, "radiation in the belt " + radiation);
        Pose clear = new Pose(belt.position().plus(new Vec3d(0, 40_000, 0)), belt.orientation(),
                belt.velocity(), belt.angularVelocity());
        helper.assertTrue(space.environment().at(clear).radiation() < 1, "the belt has no outside");
        double luna = space.environment().at(world(helper, MOON), new BlockPos(0, 100, 0)).pressure();
        helper.assertTrue(luna == 0, "Luna has air: " + luna);
        helper.succeed();
    }
}
