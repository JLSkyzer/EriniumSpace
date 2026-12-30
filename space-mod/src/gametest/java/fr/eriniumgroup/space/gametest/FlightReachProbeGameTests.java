package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.bridge.axion.BodyProbe;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Lot 4, tâche 2c : ce que la zone de vol fait d'un engin qui monte, plonge ou avance, mesuré avant de toucher au
 * recentrage. Les valeurs sont au journal (lignes {@code flight probe …}) et dans « Écarts à l'exécution » du plan du
 * lot 4. Les réglages de la plongée sont les plus serrés (128 blocs en hauteur), pour que ces essais disent la même chose
 * quels que soient les défauts.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class FlightReachProbeGameTests {
    private static final double SPEED = 650;
    private static final Id CRAFT = TestDeclarations.CRAFT;
    private static final ResourceKey<Level> DEEP = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "test_deep"));

    private FlightReachProbeGameTests() {
    }

    // Sonde 2 : monter vaut-il avancer ?

    @GameTest(template = "empty", batch = "reachUp", timeoutTicks = 1200)
    public static void distanceUpAtScaleTwenty(GameTestHelper helper) {
        distance(helper, 20, "up", new Vec3d(0, 1, 0), false);
    }

    @GameTest(template = "empty", batch = "reachDown", timeoutTicks = 1200)
    public static void distanceDownAtScaleTwenty(GameTestHelper helper) {
        distance(helper, 21, "down", new Vec3d(0, -1, 0), false);
    }

    @GameTest(template = "empty", batch = "reachAlong", timeoutTicks = 1200)
    public static void distanceAlongAtScaleTwenty(GameTestHelper helper) {
        distance(helper, 22, "along", new Vec3d(1, 0, 0), false);
    }

    @GameTest(template = "empty", batch = "reachUpClose", timeoutTicks = 1200)
    public static void distanceUpAtScaleOne(GameTestHelper helper) {
        distance(helper, 23, "up", new Vec3d(0, 1, 0), true);
    }

    @GameTest(template = "empty", batch = "reachDownClose", timeoutTicks = 1200)
    public static void distanceDownAtScaleOne(GameTestHelper helper) {
        distance(helper, 24, "down", new Vec3d(0, -1, 0), true);
    }

    @GameTest(template = "empty", batch = "reachAlongClose", timeoutTicks = 1200)
    public static void distanceAlongAtScaleOne(GameTestHelper helper) {
        distance(helper, 25, "along", new Vec3d(1, 0, 0), true);
    }

    private static void distance(GameTestHelper helper, int slot, String name, Vec3d direction, boolean close) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, slot);
        UUID id = sky.craft(CRAFT);
        UUID other = close ? sky.craft(CRAFT) : null;
        int ticks = close ? 60 : 200;
        double expected = SPEED * 0.05 * ticks;
        Vec3d velocity = direction.scale(SPEED);
        Vec3d[] mark = new Vec3d[2];
        int[] seen = new int[2];
        helper.startSequence()
                .thenExecute(() -> {
                    sky.fly(id, sky.offset(0));
                    if (other != null) {
                        sky.fly(other, sky.offset(0).plus(new Vec3d(0, 0, 300)));
                    }
                })
                .thenWaitUntil(() -> {
                    sky.ready(id);
                    if (other != null) {
                        sky.ready(other);
                        sky.expectTogether(id, other, 300);
                    }
                })
                .thenExecute(() -> {
                    sky.pilot(id, GameType.CREATIVE);
                    if (direction.x() != 0) {
                        // Les chunks devant sont là : ce n'est pas leur chargement qu'on mesure.
                        sky.runway(id, (int) (close ? expected + 200 : expected / 20 + 100));
                        if (other != null) {
                            sky.runway(other, (int) expected + 200);
                        }
                    }
                })
                .thenWaitUntil(() -> {
                    sky.ready(id);
                    if (other != null) {
                        sky.ready(other);
                    }
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    sky.body(id).setMotion(velocity, Vec3d.ZERO);
                    if (other != null) {
                        sky.body(other).setMotion(velocity, Vec3d.ZERO);
                    }
                    mark[0] = sky.space(id);
                    mark[1] = sky.at(id);
                })
                .thenExecuteFor(ticks, () -> {
                    Vec3d at = sky.at(id);
                    double step = SPEED * 0.05 / sky.body(id).distanceFactor();
                    if (at.minus(mark[1]).length() > 3 * step + 8) {
                        seen[0]++;
                    }
                    if (!sky.level.isPositionEntityTicking(BlockPos.containing(at.x(), at.y(), at.z()))) {
                        seen[1]++;
                    }
                    mark[1] = at;
                    sky.body(id).setMotion(velocity, Vec3d.ZERO);
                    if (other != null) {
                        sky.body(other).setMotion(velocity, Vec3d.ZERO);
                    }
                })
                .thenExecute(() -> {
                    Vec3d made = sky.space(id).minus(mark[0]);
                    double along = made.x() * direction.x() + made.y() * direction.y() + made.z() * direction.z();
                    EriniumSpace.LOGGER.info(String.format(Locale.ROOT, "flight probe S2 %s scale %.1f: %.1f m in %d "
                                    + "ticks at %.0f m/s (%.1f%% of %.0f), %d jumps, %d ticks in a chunk that does "
                                    + "not tick, at y %.1f", name, sky.body(id).distanceFactor(), along, ticks, SPEED,
                            100 * along / expected, expected, seen[0], seen[1], sky.at(id).y()));
                    // L'engin fait environ 45 % du chemin de la vitesse demandée, autant dans les trois directions (cause
                    // non établie ici) : ce seuil vérifie seulement qu'il a bougé.
                    helper.assertTrue(along > expected / 4, "the probe saw nothing: " + along + " m of " + expected);
                    sky.close();
                })
                .thenSucceed();
    }

    // Sonde 3 : un engin qui plonge peut-il être perdu ?

    @GameTest(template = "empty", batch = "plunge", timeoutTicks = 1200)
    public static void aPlungeIsNeverLostAtScaleTwenty(GameTestHelper helper) {
        plunge(helper, 26, "vertical", false, false);
    }

    @GameTest(template = "empty", batch = "plungeClose", timeoutTicks = 1200)
    public static void aPlungeIsNeverLostAtScaleOne(GameTestHelper helper) {
        plunge(helper, 27, "vertical", false, true);
    }

    @GameTest(template = "empty", batch = "plungeSlant", timeoutTicks = 1200)
    public static void aSlantedPlungeIsNeverLostAtScaleTwenty(GameTestHelper helper) {
        plunge(helper, 28, "slanted", true, false);
    }

    @GameTest(template = "empty", batch = "plungeSlantClose", timeoutTicks = 1200)
    public static void aSlantedPlungeIsNeverLostAtScaleOne(GameTestHelper helper) {
        plunge(helper, 29, "slanted", true, true);
    }

    /** Blocs de chunks tenus devant un engin avant de le lancer. */
    private static final int PATH = 160;

    /**
     * L'engin est posé à 1400 blocs de l'origine de sa case, dont les chunks ne tournent plus, 30 blocs au-dessus de la
     * limite, puis lancé vers le bas à 650 m/s. En biais, il franchit la limite de distance au même moment.
     */
    private static void plunge(GameTestHelper helper, int slot, String name, boolean slanted, boolean close) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, slot);
        UUID id = sky.craft(CRAFT);
        UUID other = close ? sky.craft(CRAFT) : null;
        double half = SPEED / Math.sqrt(2);
        Vec3d velocity = slanted ? new Vec3d(half, -half, 0) : new Vec3d(0, -SPEED, 0);
        double threshold = 128 - 128;
        ServerPlayer[] pilot = new ServerPlayer[1];
        Assembly[] crafts = new Assembly[2];
        Vec3d[] origin = new Vec3d[1];
        // 0 : plus bas vu ; 1 : y au tick précédent.
        double[] low = {Double.POSITIVE_INFINITY, 0};
        // 0 : tick courant ; 1 : premier sous la limite ; 2 : premier recentrage en hauteur ; 3 : retrait.
        int[] tick = {0, -1, -1, -1};
        helper.startSequence()
                .thenExecute(() -> {
                    Settings.hold(SpaceConfig.RECENTER_HEIGHT, 128d);
                    Settings.hold(SpaceConfig.RECENTER_RADIUS, slanted ? 1430d : 4096d);
                    sky.fly(id, sky.offset(0));
                    if (other != null) {
                        sky.fly(other, sky.offset(0).plus(new Vec3d(0, 0, 300)));
                    }
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(Settings.settled(), "settings not taken yet");
                    sky.ready(id);
                    if (other != null) {
                        sky.ready(other);
                        sky.expectTogether(id, other, 300);
                    }
                })
                .thenIdle(2)
                .thenExecute(() -> pilot[0] = sky.pilot(id, GameType.SURVIVAL))
                .thenIdle(5)
                .thenExecute(() -> {
                    origin[0] = sky.origin(id);
                    for (UUID craft : other == null ? List.of(id) : List.of(id, other)) {
                        WorldPos now = sky.body(craft).location();
                        sky.body(craft).moveTo(new WorldPos(now.dimension(), new Vec3d(origin[0].x() + 1400,
                                threshold + 30, now.position().z()), now.orientation()), false);
                    }
                })
                .thenIdle(3)
                .thenExecute(sky::unforce)
                .thenWaitUntil(() -> {
                    sky.ready(id);
                    if (other != null) {
                        sky.ready(other);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(!sky.level.isPositionEntityTicking(BlockPos.containing(
                        origin[0].x(), origin[0].y(), origin[0].z())), "the origin of the cell still ticks"))
                // Le serveur d'essai enchaîne les ticks : les chunks du trajet sont chargés avant le départ. Sans cela
                // un chunk en retard fait retenir l'engin par AxionEngine (R-649, arrivé en passe complète), à l'arrêt
                // sous la limite dans un chunk qui ne tourne pas, d'où rien ne le remonte avant qu'il tourne.
                .thenExecute(() -> {
                    sky.runway(id, PATH);
                    if (other != null) {
                        sky.runway(other, PATH);
                    }
                })
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> {
                    crafts[0] = assembly(sky, id);
                    crafts[1] = other == null ? null : assembly(sky, other);
                    low[1] = sky.at(id).y();
                    push(crafts, velocity);
                })
                .thenExecuteFor(140, () -> {
                    tick[0]++;
                    if (!alive(crafts[0]) || crafts[1] != null && !alive(crafts[1])) {
                        tick[3] = tick[3] < 0 ? tick[0] : tick[3];
                    }
                    if (alive(crafts[0])) {
                        double y = crafts[0].transform().position().y;
                        low[0] = Math.min(low[0], y);
                        if (y < threshold && tick[1] < 0) {
                            tick[1] = tick[0];
                        }
                        if (tick[1] >= 0 && tick[2] < 0 && y > low[1] + 40) {
                            tick[2] = tick[0];
                        }
                        low[1] = y;
                    }
                    push(crafts, velocity);
                })
                .thenExecute(() -> {
                    boolean kept = alive(crafts[0]) && (crafts[1] == null || alive(crafts[1]));
                    String said = String.format(Locale.ROOT, "flight probe S3 %s scale %s: craft %s, lowest y %.1f, "
                                    + "under the threshold at tick %d, brought up at tick %d, lost at tick %d, pilot "
                                    + "health %.1f seated %s", name, close ? "1" : "20", kept ? "kept" : "LOST", low[0],
                            tick[1], tick[2], tick[3], pilot[0].getHealth(), pilot[0].getVehicle() != null);
                    EriniumSpace.LOGGER.info(said);
                    helper.assertTrue(tick[1] >= 0, "the probe saw nothing: " + said);
                    // La hauteur se corrige sans attendre de chunks : la colonne de l'engin tourne déjà.
                    helper.assertTrue(tick[2] >= 0 && tick[2] - tick[1] <= 5, "not brought up at once: " + said);
                    helper.assertTrue(kept && low[0] > sky.level.getMinBuildHeight() - 64, said);
                    helper.assertTrue(pilot[0].getVehicle() != null && pilot[0].getHealth() == pilot[0].getMaxHealth(),
                            said);
                    Settings.release(SpaceConfig.RECENTER_HEIGHT);
                    Settings.release(SpaceConfig.RECENTER_RADIUS);
                    sky.close();
                })
                .thenSucceed();
    }

    private static Assembly assembly(FlightGameTests.Sky sky, UUID id) {
        return AxionApi.get().assemblies().byId(sky.body(id).key().orElseThrow()).orElseThrow();
    }

    private static boolean alive(Assembly craft) {
        return craft.isValid() && !craft.entity().isRemoved();
    }

    private static void push(Assembly[] crafts, Vec3d velocity) {
        for (Assembly craft : crafts) {
            if (craft != null && alive(craft)) {
                craft.setLinearVelocity(new Vec3(velocity.x(), velocity.y(), velocity.z()));
            }
        }
    }

    // Sonde 4 : AxionEngine à 1500 blocs hors de la hauteur de construction.

    /**
     * Un buggy, son pilote assis, un porte-armure debout dessus et un treuil attaché, déplacés d'un bloc (le déplacement
     * du recentrage) à 1500 blocs au-dessus puis au-dessous de la hauteur des cases, dans un monde dont les blocs vont de
     * -2032 à -2017.
     */
    @GameTest(template = "empty", batch = "reachDeep", timeoutTicks = 1200)
    public static void probeCraftFarOutsideTheBuildHeight(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        ServerLevel level = helper.getLevel().getServer().getLevel(DEEP);
        helper.assertTrue(level != null, "no test_deep dimension");
        Deep deep = new Deep(helper, level);
        double[] heights = {128 + 1500, 128, 128 - 1500, 128};
        var sequence = helper.startSequence()
                .thenWaitUntil(deep::loaded)
                .thenExecute(deep::spawn)
                .thenWaitUntil(deep::ready)
                .thenExecute(deep::board)
                .thenWaitUntil(deep::standing);
        for (double height : heights) {
            sequence = sequence
                    .thenExecute(() -> deep.move(height))
                    .thenIdle(40)
                    .thenExecute(() -> deep.judge("at y " + height + ", still"))
                    .thenExecute(() -> deep.drift(new Vec3d(10, 4, 0)))
                    .thenIdle(20)
                    .thenExecute(() -> deep.drift(Vec3d.ZERO))
                    .thenIdle(20)
                    .thenExecute(() -> deep.judge("at y " + height + ", after moving"));
        }
        sequence.thenExecute(() -> {
            deep.close();
            helper.assertTrue(deep.problems.isEmpty(), String.join("; ", deep.problems));
        }).thenSucceed();
    }

    private static final class Deep {
        private static final double X = 0.5;
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final List<String> problems = new ArrayList<>();
        private final List<ChunkPos> forced = new ArrayList<>();
        private Assembly buggy;
        private Assembly winch;
        private ServerPlayer pilot;
        private ArmorStand stand;
        private PilotableBody body;

        private Deep(GameTestHelper helper, ServerLevel level) {
            this.helper = helper;
            this.level = level;
            for (int x = -2; x <= 5; x++) {
                for (int z = -2; z <= 2; z++) {
                    if (level.setChunkForced(x, z, true)) {
                        forced.add(new ChunkPos(x, z));
                    }
                }
            }
        }

        private void loaded() {
            helper.assertTrue(level.isPositionEntityTicking(new BlockPos(0, 128, 0)), "chunk not loaded yet");
        }

        private void spawn() {
            PhysicsService physics = AxionApi.get().physics();
            physics.setEnvironment(DEEP, new DimensionEnvironment(DimensionEnvironment.Vector.ZERO,
                    DimensionEnvironment.Vector.ZERO, new DimensionEnvironment.Air(0, 63, 8500, 288.15)));
            buggy = spawn("example/buggy", X);
            winch = spawn("example/winch_rope", X + 4);
        }

        private Assembly spawn(String definition, double x) {
            return AxionApi.get().assemblies().spawn(level,
                    new DefinitionRef(ResourceLocation.fromNamespaceAndPath("axion", definition)), new Vec3(x, 128, 0.5),
                    new Quaternionf());
        }

        private void ready() {
            helper.assertTrue(buggy.isValid() && !buggy.seats().isEmpty() && buggy.massProperties().isPresent()
                    && winch.isValid() && winch.massProperties().isPresent(), "craft not simulated yet");
        }

        private void board() {
            pilot = TestPlayers.connected(helper);
            pilot.setGameMode(GameType.CREATIVE);
            pilot.teleportTo(level, X, 130, 3.5, 0, 0);
            helper.assertTrue(buggy.seat("conducteur", pilot).seated(), "the pilot is not seated");
            var attached = buggy.attachments().attach("attelage", winch, "sortie_cable");
            helper.assertTrue(!buggy.attachments().list().isEmpty(), "not attached: " + attached.status());
            stand = EntityType.ARMOR_STAND.create(level);
            Vec3 at = buggy.transform().position();
            stand.setPos(at.x, at.y + 2, at.z);
            level.addFreshEntity(stand);
            body = BodyProbe.of(buggy);
        }

        private void standing() {
            helper.assertTrue(body.carried().contains(stand),
                    "nothing stands on the craft: " + stand.position() + " over " + buggy.transform().position());
        }

        private void move(double height) {
            WorldPos now = body.location();
            body.moveTo(new WorldPos(now.dimension(), new Vec3d(X, height, 0.5), Quat.IDENTITY), false);
            drift(Vec3d.ZERO);
        }

        private void drift(Vec3d velocity) {
            Vec3 way = new Vec3(velocity.x(), velocity.y(), velocity.z());
            buggy.setLinearVelocity(way);
            winch.setLinearVelocity(way);
        }

        private void judge(String when) {
            boolean valid = buggy.isValid() && !buggy.entity().isRemoved() && winch.isValid()
                    && !winch.entity().isRemoved();
            Vec3 at = buggy.transform().position();
            Vec3 other = winch.transform().position();
            double asked = Double.parseDouble(when.substring(5, when.indexOf(',')));
            double seated = pilot.position().distanceTo(at);
            double stood = stand.position().distanceTo(at);
            boolean carried = valid && body.carried().contains(stand);
            int links = valid ? buggy.attachments().list().size() : 0;
            String said = String.format(Locale.ROOT, "flight probe S4 %s: valid %s, craft y %.2f, winch %.2f blocks "
                            + "away, pilot seated %s at %.2f blocks, standing one at %.2f blocks carried %s, %d "
                            + "attachment(s), health %.1f, craft chunk ticks %s", when, valid, at.y,
                    other.distanceTo(at), pilot.getVehicle() != null, seated, stood, carried, links, pilot.getHealth(),
                    level.isPositionEntityTicking(BlockPos.containing(at)));
            EriniumSpace.LOGGER.info(said);
            boolean fine = valid && Math.abs(at.y - asked) < 40 && pilot.getVehicle() != null && seated < 5
                    && stood < 5 && carried && links == 1 && other.distanceTo(at) < 12
                    && pilot.getHealth() == pilot.getMaxHealth();
            if (!fine) {
                problems.add(said);
            }
        }

        private void close() {
            if (stand != null) {
                stand.discard();
            }
            if (pilot != null) {
                pilot.stopRiding();
                pilot.server.getPlayerList().remove(pilot);
            }
            for (Assembly craft : new Assembly[] {buggy, winch}) {
                if (craft != null && craft.isValid()) {
                    craft.remove();
                }
            }
            AxionApi.get().physics().setEnvironment(DEEP, DimensionEnvironment.NONE);
            forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
        }
    }
}
