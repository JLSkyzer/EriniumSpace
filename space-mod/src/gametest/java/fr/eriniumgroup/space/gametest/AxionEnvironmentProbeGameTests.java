package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.DimensionEnvironment.Air;
import dev.axion.api.physics.DimensionEnvironment.Vector;
import dev.axion.api.physics.DimensionEnvironmentSetting;
import dev.axion.api.physics.DistanceScaleSetting;
import dev.axion.api.physics.EnvironmentSample;
import dev.axion.api.physics.EnvironmentZone;
import dev.axion.api.physics.EnvironmentZone.Operation;
import dev.axion.api.physics.EnvironmentZones;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Lot 4, tâche 1 : les zones et la gravité d'AxionEngine à l'épingle, mesurées avant que le pont n'en dépende. Elles
 * jugent des faits (le plan du lot 4 dit ce qu'on en attend), écrivent la valeur lue au journal (ligne
 * {@code axion env probe …}) et restent comme essais de non-régression à chaque changement d'épingle. Sans AxionEngine
 * (ou sans les zones d'environnement), elles passent en le disant.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AxionEnvironmentProbeGameTests {
    private static final ResourceKey<Level> FLIGHT = ResourceKey.create(Registries.DIMENSION,
            new ResourceLocation(EriniumSpace.ID, "test_flight"));
    private static final ResourceLocation FLIGHT_STEM = new ResourceLocation(EriniumSpace.ID, "test_flight");
    private static final DefinitionRef BUGGY = new DefinitionRef(new ResourceLocation("axion", "example/buggy"));
    private static final String PREFIX = "eriniumspace:probe/";
    private static final Vector EARTH = new Vector(0, -9.81, 0);

    private AxionEnvironmentProbeGameTests() {
    }

    /** P4 : poser, échantillonner, retirer une zone ; priorité ; formats d'identifiant acceptés et refusés. */
    @GameTest(template = "empty", batch = "axionEnvZones", timeoutTicks = 400)
    public static void probeZonePutRemoveAndSample(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        ServerLevel level = flight(helper);
        EnvironmentZones zones = physics.environmentZones(FLIGHT);
        String box = PREFIX + "box";
        String sphere = PREFIX + "sphere";
        String uuid = "eriniumspace:zone/0123456789abcdef0123456789abcdef";
        Vec3 inside = new Vec3(200000.5, 150, 0.5);
        Vec3 outside = new Vec3(200100.5, 150, 0.5);
        double[] seen = new double[12];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    clear(zones);
                    physics.setEnvironment(FLIGHT, new DimensionEnvironment(EARTH, Vector.ZERO, new Air(1.225, 63, 8500, 288.15)));
                    zones.put(EnvironmentZone.box(box, new Vector(199990, 100, -10), new Vector(200010, 200, 10))
                            .gravity(new Vector(0, -1.6, 0), Operation.REPLACE)
                            .airDensity(0.2, Operation.REPLACE).airTemperature(200, Operation.REPLACE));
                    seen[0] = physics.environmentAt(level, inside).gravity().y();
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    EnvironmentSample in = physics.environmentAt(level, inside);
                    EnvironmentSample out = physics.environmentAt(level, outside);
                    seen[1] = in.gravity().y();
                    seen[2] = out.gravity().y();
                    EriniumSpace.LOGGER.info("axion env probe P4: box zone, gravity y inside {} in the tick it was put and {} two"
                            + " ticks later, {} outside; air density inside {} (outside {}), temperature inside {} K (outside {} K);"
                            + " zones {}", seen[0], seen[1], seen[2], in.airDensity(), out.airDensity(), in.airTemperature(),
                            out.airTemperature(), zones.zones().size());
                    helper.assertTrue(Math.abs(seen[1] + 1.6) < 1e-6, "gravity inside the zone is " + seen[1]);
                    helper.assertTrue(Math.abs(seen[2] + 9.81) < 1e-6, "gravity outside the zone is " + seen[2]);
                    helper.assertTrue(Math.abs(in.airDensity() - 0.2) < 1e-6, "air density inside is " + in.airDensity());
                    helper.assertTrue(Math.abs(in.airTemperature() - 200) < 1e-6, "air temperature inside is " + in.airTemperature());
                    // Deux zones sur la même place : la priorité la plus haute est appliquée en dernier.
                    zones.put(EnvironmentZone.box(PREFIX + "high", new Vector(199990, 100, -10), new Vector(200010, 200, 10))
                            .priority(5).gravity(new Vector(0, -3.0, 0), Operation.REPLACE));
                    zones.put(EnvironmentZone.box(PREFIX + "low", new Vector(199990, 100, -10), new Vector(200010, 200, 10))
                            .priority(1).gravity(new Vector(0, -0.5, 0), Operation.REPLACE));
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    seen[3] = physics.environmentAt(level, inside).gravity().y();
                    List<String> order = zones.zones().stream().map(EnvironmentZone::id).toList();
                    EriniumSpace.LOGGER.info("axion env probe P4: three zones on the same place (priority 0, 5 and 1), gravity y"
                            + " read {}; the order they are applied in: {}", seen[3], order);
                    helper.assertTrue(Math.abs(seen[3] + 3.0) < 1e-6, "the highest priority did not win: " + seen[3]);
                    boolean removed = zones.remove(PREFIX + "high");
                    boolean again = zones.remove(PREFIX + "high");
                    zones.remove(PREFIX + "low");
                    EriniumSpace.LOGGER.info("axion env probe P4: remove returned {} then {} the second time", removed, again);
                    helper.assertTrue(removed && !again, "remove returned " + removed + " then " + again);
                    zones.put(EnvironmentZone.sphere(sphere, new Vector(200000, 150, 0), 10)
                            .gravity(new Vector(0, -1.0, 0), Operation.REPLACE));
                    zones.remove(box);
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    double centre = physics.environmentAt(level, inside).gravity().y();
                    double edge = physics.environmentAt(level, new Vec3(200012.5, 150, 0.5)).gravity().y();
                    EriniumSpace.LOGGER.info("axion env probe P4: box removed, sphere of radius 10: gravity y {} at its centre and"
                            + " {} 12.5 blocks from it", centre, edge);
                    helper.assertTrue(Math.abs(centre + 1.0) < 1e-6 && Math.abs(edge + 9.81) < 1e-6, "sphere zone: " + centre
                            + " at the centre and " + edge + " outside");
                    zones.remove(sphere);
                    List<String> verdict = new ArrayList<>();
                    for (String id : new String[] {uuid, "eriniumspace:zone/a", "eriniumspace:Zone", "zone", "eriniumspace:",
                            "eriniumspace:with space", ":zone", "Eriniumspace:zone"}) {
                        try {
                            zones.put(EnvironmentZone.box(id, new Vector(0, 0, 0), new Vector(1, 1, 1)));
                            verdict.add("'" + id + "' accepted");
                            zones.remove(id);
                        } catch (RuntimeException e) {
                            verdict.add("'" + id + "' refused: " + e.getClass().getSimpleName() + " " + e.getMessage());
                        }
                    }
                    EriniumSpace.LOGGER.info("axion env probe P4: identifiers: {}", verdict);
                    helper.assertTrue(verdict.get(0).contains("accepted"), "the identifier we plan to use is refused: " + verdict.get(0));
                    helper.assertTrue(verdict.get(2).contains("refused") && verdict.get(3).contains("refused"),
                            "malformed identifiers were accepted: " + verdict);
                    clear(zones);
                    physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
                }))
                .thenSucceed();
    }

    /** P5 : la gravité d'une zone fait tomber un engin à l'accélération qu'elle dit, et plus rien hors de la zone. */
    @GameTest(template = "empty", batch = "axionEnvZoneGravity", timeoutTicks = 900)
    public static void probeZoneGravityMovesAnAssembly(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        EnvironmentZones zones = physics.environmentZones(FLIGHT);
        Craft craft = new Craft(helper, flight(helper), new Vec3(210000.5, 300, 0.5), 1);
        Vec3[] before = new Vec3[3];
        Vec3[] speed = new Vec3[3];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    clear(zones);
                    // Pas d'air : aucune traînée, la chute est celle de la gravité seule.
                    physics.setEnvironment(FLIGHT, new DimensionEnvironment(EARTH, Vector.ZERO, new Air(0, 63, 8500, 288.15)));
                    zones.put(EnvironmentZone.box(PREFIX + "moon", new Vector(209900, 0, -100), new Vector(210100, 400, 100))
                            .gravity(new Vector(0, -1.6, 0), Operation.REPLACE));
                }))
                .thenWaitUntil(guard(craft::loaded))
                .thenExecute(guard(craft::spawn))
                .thenWaitUntil(guard(craft::ready))
                .thenExecute(guard(() -> {
                    before[0] = craft.assembly.transform().position();
                    speed[0] = craft.assembly.linearVelocity();
                }))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    before[1] = craft.assembly.transform().position();
                    speed[1] = craft.assembly.linearVelocity();
                    zones.remove(PREFIX + "moon");
                }))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    before[2] = craft.assembly.transform().position();
                    speed[2] = craft.assembly.linearVelocity();
                    double inZone = (speed[1].y - speed[0].y) / 2.0;
                    double outside = (speed[2].y - speed[1].y) / 2.0;
                    EriniumSpace.LOGGER.info("axion env probe P5: a free craft with no air: inside a zone of gravity 1.6 its vertical"
                            + " speed went from {} to {} m/s in 40 ticks (acceleration {} m/s2, fell {} blocks, 2 s: expected"
                            + " 3.2 from rest); after the zone was removed the world's 9.81 gave {} m/s2 (speed {} then {}, fell {}"
                            + " blocks, expected 19.6 from rest plus what it had)", speed[0].y, speed[1].y, inZone,
                            before[0].y - before[1].y, outside, speed[1].y, speed[2].y, before[1].y - before[2].y);
                    clear(zones);
                    physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
                    craft.close();
                    helper.assertTrue(inZone < -1.2 && inZone > -2.2, "acceleration inside the zone: " + inZone);
                    helper.assertTrue(outside < -8.5 && outside > -11, "acceleration outside the zone: " + outside);
                }))
                .thenSucceed();
    }

    /** P6 : le plafond de zones par dimension, ce que dit le refus, ce qui libère une place. */
    @GameTest(template = "empty", batch = "axionEnvZoneCap", timeoutTicks = 400)
    public static void probeZoneCapAndRefusal(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        EnvironmentZones zones = physics.environmentZones(FLIGHT);
        EnvironmentZones other = physics.environmentZones(helper.getLevel().dimension());
        helper.startSequence()
                .thenExecute(guard(() -> {
                    clear(zones);
                    clear(other);
                    int before = zones.zones().size();
                    int placed = 0;
                    String refusal = null;
                    String kind = null;
                    for (int i = 0; i < 200 && refusal == null; i++) {
                        try {
                            zones.put(zone(PREFIX + "cap" + i));
                            placed++;
                        } catch (IllegalStateException e) {
                            refusal = e.getMessage();
                            kind = e.getClass().getSimpleName();
                        }
                    }
                    boolean replace;
                    boolean room;
                    try {
                        zones.put(zone(PREFIX + "cap3").gravity(new Vector(0, -2, 0), Operation.REPLACE));
                        replace = true;
                    } catch (RuntimeException e) {
                        replace = false;
                    }
                    zones.remove(PREFIX + "cap7");
                    try {
                        zones.put(zone(PREFIX + "capNew".toLowerCase()));
                        room = true;
                    } catch (RuntimeException e) {
                        room = false;
                    }
                    boolean otherWorld;
                    try {
                        other.put(zone(PREFIX + "elsewhere"));
                        otherWorld = true;
                    } catch (RuntimeException e) {
                        otherWorld = false;
                    }
                    EriniumSpace.LOGGER.info("axion env probe P6: {} zones before, {} accepted then refused with {} '{}'; replacing"
                            + " a zone of the same id at the cap: {}; after removing one a new one fits: {}; another dimension"
                            + " accepts its own zone: {}", before, placed, kind, refusal, replace, room, otherWorld);
                    clear(zones);
                    clear(other);
                    helper.assertTrue(refusal != null, "no refusal after " + placed + " zones");
                    helper.assertTrue(before + placed == 64, "the cap is " + (before + placed) + ", not 64");
                    helper.assertTrue(refusal.contains("eriniumspace"), "the refusal does not name the mod: " + refusal);
                    helper.assertTrue(replace && room && otherWorld, "replace " + replace + ", room after remove " + room
                            + ", other dimension " + otherWorld);
                }))
                .thenSucceed();
    }

    /** P7 : une gravité centrée sur un point, rendue par une force à chaque tic, sans double comptage. */
    @GameTest(template = "empty", batch = "axionEnvRadial", timeoutTicks = 900)
    public static void probeRadialGravityByApplyForce(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        Vec3 centre = new Vec3(220000.5, 300, 0.5);
        Craft craft = new Craft(helper, flight(helper), centre.add(1000, 0, 0), 1);
        double pull = 1.62;
        Vec3[] at = new Vec3[3];
        Vec3[] speed = new Vec3[2];
        double[] mass = new double[1];
        helper.startSequence()
                .thenExecute(guard(() -> physics.setEnvironment(FLIGHT, new DimensionEnvironment(Vector.ZERO, Vector.ZERO,
                        new Air(0, 63, 8500, 288.15)))))
                .thenWaitUntil(guard(craft::loaded))
                .thenExecute(guard(craft::spawn))
                .thenWaitUntil(guard(craft::ready))
                .thenExecute(guard(() -> {
                    mass[0] = craft.assembly.massProperties().orElseThrow().mass();
                    at[0] = craft.assembly.transform().position();
                }))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    at[1] = craft.assembly.transform().position();
                    speed[0] = craft.assembly.linearVelocity();
                }))
                .thenExecuteFor(100, guard(() -> {
                    Vec3 here = craft.assembly.transform().position();
                    Vec3 towards = centre.subtract(here).normalize();
                    craft.assembly.applyForce(towards.scale(mass[0] * pull), null);
                }))
                .thenExecute(guard(() -> {
                    at[2] = craft.assembly.transform().position();
                    speed[1] = craft.assembly.linearVelocity();
                    Vec3 drift = at[1].subtract(at[0]);
                    Vec3 moved = at[2].subtract(at[1]);
                    EriniumSpace.LOGGER.info("axion env probe P7: craft of {} kg 1000 blocks from a centre, world gravity zero and no"
                            + " air: it drifted {} blocks in 40 ticks with no force; then a force of mass times {} m/s2 towards the"
                            + " centre every tick for 100 ticks (5 s, expected {} blocks from rest) moved it {} (speed {} then {})",
                            mass[0], drift.length(), pull, 0.5 * pull * 25, moved, speed[0], speed[1]);
                    craft.close();
                    physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
                    helper.assertTrue(drift.length() < 0.5, "the craft drifted " + drift.length() + " blocks without a force");
                    helper.assertTrue(-moved.x > 16 && -moved.x < 25, "moved " + moved.x + " blocks towards the centre, expected 20");
                    helper.assertTrue(Math.abs(moved.y) < 1 && Math.abs(moved.z) < 1, "lateral drift " + moved);
                }))
                .thenSucceed();
    }

    /** P9 : ce que la lecture de l'environnement dit de sa source ; les zones d'un monde fermé puis rouvert. */
    @GameTest(template = "empty", batch = "axionEnvPrecedence", timeoutTicks = 600)
    public static void probeSetEnvironmentSourceAndZonesOfAClosedWorld(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = flight(helper);
        ResourceKey<Level> key = Worlds.key("probe_zones_world");
        int[] counts = new int[3];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    physics.setEnvironment(FLIGHT, new DimensionEnvironment(new Vector(0, -3, 0), null, null));
                    DimensionEnvironmentSetting setting = physics.environment(level);
                    EnvironmentSample sample = physics.environmentAt(level, new Vec3(0.5, 150, 0.5));
                    EriniumSpace.LOGGER.info("axion env probe P9: after setEnvironment(gravity 3, no wind, no air): the setting says"
                            + " gravity from {}, wind from {}, air from {}, gusts from {}; effective gravity {} wind {} air density {}",
                            setting.gravity(), setting.wind(), setting.air(), setting.gusts(), sample.gravity(), sample.wind(),
                            sample.airDensity());
                    helper.assertTrue(setting.gravity() == DistanceScaleSetting.Source.API, "gravity source " + setting.gravity());
                    helper.assertTrue(Math.abs(sample.gravity().y() + 3) < 1e-6, "effective gravity " + sample.gravity());
                    physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
                    DimensionEnvironmentSetting cleared = physics.environment(level);
                    EriniumSpace.LOGGER.info("axion env probe P9: after setEnvironment(NONE): gravity from {}, air from {}",
                            cleared.gravity(), cleared.air());
                    helper.assertTrue(cleared.gravity() != DistanceScaleSetting.Source.API, "NONE did not clear the API setting");
                }))
                .thenExecute(guard(() -> {
                    Worlds.create(server, key, FLIGHT_STEM, 41L);
                    EnvironmentZones zones = physics.environmentZones(key);
                    zones.put(zone(PREFIX + "world").gravity(new Vector(0, -1.6, 0), Operation.REPLACE));
                    counts[0] = zones.zones().size();
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    Worlds.close(server, server.getLevel(key));
                    Worlds.erase(server, key);
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    try {
                        counts[1] = physics.environmentZones(key).zones().size();
                    } catch (RuntimeException e) {
                        counts[1] = -1;
                        EriniumSpace.LOGGER.info("axion env probe P9: reading the zones of a closed world throws {}", e.toString());
                    }
                    Worlds.create(server, key, FLIGHT_STEM, 41L);
                    counts[2] = physics.environmentZones(key).zones().size();
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    EriniumSpace.LOGGER.info("axion env probe P9: a world with one zone has {} zone; once closed (its folder erased)"
                            + " the dimension still lists {}; reopened under the same key it lists {}", counts[0], counts[1],
                            counts[2]);
                    physics.environmentZones(key).zones().forEach(each -> physics.environmentZones(key).remove(each.id()));
                    Worlds.close(server, server.getLevel(key));
                    Worlds.erase(server, key);
                    helper.assertTrue(counts[0] == 1, "the zone was not put: " + counts[0]);
                    // Mesuré le 27/12 : AxionEngine garde en mémoire les zones d'une dimension fermée puis rouverte sous la même
                    // clé (dans la même vie du serveur) : le pont doit les retirer à la fermeture d'un monde, sinon elles
                    // comptent dans le plafond de 64, et reposer un identifiant déjà là le remplace sans doublon.
                    helper.assertTrue(counts[2] == counts[0], "the zones of a closed world: " + counts[0] + " before, " + counts[2]
                            + " once reopened under the same key");
                }))
                .thenSucceed();
    }

    /**
     * Demandé par AxionEngine : de combien un engin libre, seul dans un monde sans pesanteur ni air où il n'y a qu'une
     * zone à 1,6 m/s², accélère en un tick, et ce que rend {@code environmentAt} à sa place. Chaque definition, dans la
     * zone puis sous la même pesanteur posée au monde entier.
     */
    @GameTest(template = "empty", batch = "axionEnvZoneFall", timeoutTicks = 1600)
    public static void probeLoneCraftFallPerTick(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        PhysicsService physics = AxionApi.get().physics();
        ServerLevel level = flight(helper);
        EnvironmentZones zones = physics.environmentZones(FLIGHT);
        Vector low = new Vector(0, -1.6, 0);
        Air none = new Air(0, 63, 8500, 288.15);
        DefinitionRef[] definitions = {BUGGY, BUGGY,
                new DefinitionRef(new ResourceLocation(EriniumSpace.ID, "two_seats")),
                new DefinitionRef(new ResourceLocation(EriniumSpace.ID, "two_seats"))};
        GameTestSequence sequence = helper.startSequence();
        for (int run = 0; run < definitions.length; run++) {
            boolean zoned = run % 2 == 0;
            Vec3 at = new Vec3(230000.5 + run * 1000, 300, 0.5);
            Craft craft = new Craft(helper, level, at, 1);
            craft.definition = definitions[run];
            List<String> ticks = new ArrayList<>();
            double[] previous = new double[3];
            sequence.thenExecute(guard(() -> {
                        clear(zones);
                        physics.setEnvironment(FLIGHT,
                                new DimensionEnvironment(zoned ? Vector.ZERO : low, Vector.ZERO, none));
                        if (zoned) {
                            zones.put(EnvironmentZone.sphere(PREFIX + "lone",
                                    new Vector(at.x, at.y, at.z), 100).gravity(low, Operation.REPLACE));
                        }
                    }))
                    .thenWaitUntil(guard(craft::loaded))
                    .thenExecute(guard(craft::spawn))
                    .thenWaitUntil(guard(craft::ready))
                    .thenIdle(5)
                    .thenExecute(guard(() -> {
                        previous[0] = craft.assembly.linearVelocity().y;
                        previous[1] = craft.assembly.transform().position().y;
                        previous[2] = previous[0];
                    }))
                    .thenIdle(1)
                    .thenExecuteFor(20, guard(() -> {
                        double speed = craft.assembly.linearVelocity().y;
                        double height = craft.assembly.transform().position().y;
                        EnvironmentSample sample = physics.environmentAt(level, craft.assembly.transform().position());
                        ticks.add(String.format(java.util.Locale.ROOT, "v %.6f a %.4f dy %.6f g %.4f rho %.4f",
                                speed, (speed - previous[0]) * 20, height - previous[1], sample.gravity().y(),
                                sample.airDensity()));
                        previous[0] = speed;
                        previous[1] = height;
                    }))
                    .thenExecute(guard(() -> {
                        double mean = (previous[0] - previous[2]) * 20 / (ticks.size());
                        EriniumSpace.LOGGER.info("axion env probe fall: {} alone, gravity 1.6 {}: mass {} kg, scale {},"
                                + " mean acceleration {} m/s2 over {} ticks; each tick: {}", craft.definition.id(),
                                zoned ? "from one zone" : "of the whole world, no zone",
                                craft.assembly.massProperties().orElseThrow().mass(), craft.assembly.distanceScale(),
                                mean, ticks.size(), String.join(" | ", ticks));
                        craft.close();
                        clear(zones);
                        physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
                        helper.assertTrue(mean < -1.0 && mean > -1.8, "acceleration " + mean);
                    }));
        }
        sequence.thenSucceed();
    }

    private static EnvironmentZone zone(String id) {
        return EnvironmentZone.box(id, new Vector(0, 0, 0), new Vector(10, 10, 10));
    }

    private static void clear(EnvironmentZones zones) {
        for (EnvironmentZone zone : new ArrayList<>(zones.zones())) {
            if (zone.id().startsWith(PREFIX)) {
                zones.remove(zone.id());
            }
        }
    }

    /** AxionEngine absent, désactivé, ou sans zones d'environnement : la sonde passe, et le dit. */
    private static boolean skipped(GameTestHelper helper) {
        boolean zones = Arrays.stream(PhysicsService.class.getMethods()).anyMatch(m -> m.getName().equals("environmentZones"));
        if (AxionBridge.ready() && zones) {
            return false;
        }
        EriniumSpace.LOGGER.info("axion env probe skipped: AxionEngine ready={} with environmentZones={}", AxionBridge.ready(), zones);
        helper.succeed();
        return true;
    }

    private static ServerLevel flight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().getLevel(FLIGHT);
        helper.assertTrue(level != null, "no test_flight dimension");
        return level;
    }

    private static Runnable guard(Runnable step) {
        return () -> {
            try {
                step.run();
            } catch (GameTestAssertException e) {
                throw e;
            } catch (RuntimeException | Error e) {
                throw new GameTestAssertException("probe step failed: " + e);
            }
        };
    }

    /** Un engin d'exemple libre, un observateur près de lui et les chunks tenus autour. */
    static final class Craft {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final Vec3 at;
        private final int ahead;
        private final List<ChunkPos> forced = new ArrayList<>();
        Assembly assembly;
        private ServerPlayer player;

        /** La definition posée ; le buggy d'exemple si l'essai n'en dit pas d'autre. */
        DefinitionRef definition = BUGGY;

        Craft(GameTestHelper helper, ServerLevel level, Vec3 at, int ahead) {
            this.helper = helper;
            this.level = level;
            this.at = at;
            this.ahead = ahead;
            ChunkPos centre = new ChunkPos(BlockPos.containing(at));
            for (int x = -1; x <= ahead; x++) {
                for (int z = -1; z <= 1; z++) {
                    ChunkPos chunk = new ChunkPos(centre.x + x, centre.z + z);
                    if (level.setChunkForced(chunk.x, chunk.z, true)) {
                        forced.add(chunk);
                    }
                }
            }
        }

        void loaded() {
            helper.assertTrue(level.isPositionEntityTicking(BlockPos.containing(at)), "chunk not loaded yet");
        }

        void spawn() {
            player = TestPlayers.connected(helper);
            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.teleportTo(level, at.x, at.y, at.z + 6, 0, 0);
            assembly = AxionApi.get().assemblies().spawn(level, definition, at, new Quaternionf());
        }

        void ready() {
            helper.assertTrue(assembly.isValid() && !assembly.seats().isEmpty() && assembly.massProperties().isPresent(),
                    "craft not simulated yet");
        }

        void close() {
            if (assembly != null && assembly.isValid()) {
                assembly.remove();
            }
            if (player != null) {
                player.server.getPlayerList().remove(player);
            }
            forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
            forced.clear();
        }
    }
}
