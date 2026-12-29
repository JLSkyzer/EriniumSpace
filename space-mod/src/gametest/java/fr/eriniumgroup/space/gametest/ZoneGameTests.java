package fr.eriniumgroup.space.gametest;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import java.util.Set;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.client.ZoneView;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.zones.SubjectKind;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneEnterEvent;
import fr.eriniumgroup.space.api.zones.ZoneLeaveEvent;
import fr.eriniumgroup.space.api.zones.ZoneService;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.client.ClientView;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.zones.ZoneRecord;
import fr.eriniumgroup.space.core.zones.ZoneRegistry;
import fr.eriniumgroup.space.server.SpaceServer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les zones : où elles sont, qui est dedans, leur sauvegarde. Chaque essai pose les siennes loin des autres, dans le
 * monde principal ou loin autour de Terra, et les retire.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ZoneGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id OVERWORLD = new Id("minecraft", "overworld");
        private static final Id COUNTING = new Id(EriniumSpace.ID, "test_zone_counting");
    private static final Id BROKEN = new Id(EriniumSpace.ID, "test_zone_broken");
    private static final int FAR_X = 600_000;

    /** Les appels reçus par le type d'essai : « enter:zone:sujet », « leave:… », « tick:… ». */
    private static final List<String> CALLS = new ArrayList<>();
    /** Les événements publiés : « enter:zone:sujet:sorte ». */
    private static final List<String> HEARD = new ArrayList<>();
    private static boolean listening;

    private static final Id HERD = new Id(EriniumSpace.ID, "test_herd_zone");
    static final Id THICK = new Id(EriniumSpace.ID, "test_thick_zone");
    private static final Id DUST = new Id(EriniumSpace.ID, "test_dust");

    static void declare(RegisterSpaceEvent event) {
        event.zoneType(herd());
        event.zoneType(thick());
        event.zoneType(counting());
        event.zoneType(broken());
    }

    /**
     * Une zone qui modifie les conditions : sa pesanteur est celle de ses données, sinon la moitié de celle d'avant ; elle
     * ajoute une grandeur à elle dans un monde, et de la radiation dans l'espace.
     */
    private static ZoneType thick() {
        return new ZoneType() {
            @Override
            public Id id() {
                return THICK;
            }

            @Override
            public boolean changesEnvironment() {
                return true;
            }

            @Override
            public Environment environment(Zone zone, ServerLevel level, BlockPos pos, Environment current) {
                CompoundTag data = zone.data();
                return current.toBuilder()
                        .gravity(data.contains("Gravity") ? data.getDouble("Gravity") : current.gravity() * 0.5)
                        .value(DUST, 4).build();
            }

            @Override
            public Environment environment(Zone zone, Pose pose, Environment current) {
                return current.toBuilder().radiation(current.radiation() + 7).build();
            }
        };
    }

    /** Deux zones qui se recouvrent : la plus petite, sauf priorité contraire, qui survit à un redémarrage. */
    @GameTest(template = "empty", batch = "zonesPriority")
    public static void theHigherPriorityHasTheLastWord(GameTestHelper helper) {
        BlockPos at = spot(helper, 30);
        ServerLevel level = helper.getLevel();
        Zone small = zones(helper).create(EnvironmentOverride.TYPE, inWorld(at), ZoneShapes.sphere(3), gravity(1));
        Zone big = zones(helper).create(EnvironmentOverride.TYPE, inWorld(at), ZoneShapes.sphere(9), gravity(2));
        try {
            helper.assertTrue(small.priority() == 0, "priority " + small.priority());
            helper.assertTrue(here(helper, level, at).gravity() == 1, "the smallest: " + here(helper, level, at));
            Zone raised = zones(helper).setPriority(big.id(), 5);
            helper.assertTrue(raised.priority() == 5, "priority " + raised.priority());
            helper.assertTrue(here(helper, level, at).gravity() == 2, "the higher: " + here(helper, level, at));
            helper.assertTrue(ids(zones(helper).at(level, at)).equals(List.of(big.id(), small.id())),
                    "order " + zones(helper).at(level, at));
            zones(helper).setPriority(big.id(), -5);
            helper.assertTrue(here(helper, level, at).gravity() == 1, "the lower: " + here(helper, level, at));
            zones(helper).setPriority(big.id(), 5);
            SpaceServer.get().restartZones();
            helper.assertTrue(zones(helper).get(big.id()).orElseThrow().priority() == 5
                    && here(helper, level, at).gravity() == 2, "lost by a restart");
        } finally {
            removeAll(helper, small, big);
        }
        helper.succeed();
    }

    /** Une zone d'un data pack se change, se retire et se rétablit ; le changement survit et se défait avec son lot. */
    @GameTest(template = "empty", batch = "zonesPackChanges")
    public static void aDataPackZoneCanBeChangedAndRestored(GameTestHelper helper) {
        Zone file = zones(helper).all().stream().filter(z -> z.data().getString("Note").equals("pack")).findFirst()
                .orElse(null);
        helper.assertTrue(file != null, "the data pack zone is missing");
        UUID id = file.id();
        Anchor moved = inWorld(spot(helper, 31));
        try {
            zones(helper).move(id, moved);
            zones(helper).setData(id, note("changed"));
            zones(helper).setShape(id, ZoneShapes.sphere(2));
            zones(helper).setPriority(id, 3);
            SpaceServer.get().restartZones();
            Zone kept = zones(helper).get(id).orElseThrow();
            helper.assertTrue(kept.anchor().equals(moved) && kept.data().equals(note("changed")) && kept.priority() == 3
                    && kept.shape().type().equals(ZoneShapes.SPHERE), "the change is lost: " + kept);
            helper.assertTrue(ids(zones(helper).all()).stream().filter(id::equals).count() == 1, "listed twice");
            zones(helper).remove(id);
            SpaceServer.get().restartZones();
            helper.assertTrue(zones(helper).get(id).isEmpty() && !ids(zones(helper).all()).contains(id),
                    "back after a restart");
            Zone back = zones(helper).restore(id);
            helper.assertTrue(back.anchor().equals(file.anchor()) && back.data().equals(file.data())
                    && back.priority() == 0 && back.shape().params().equals(file.shape().params()), "restored: " + back);
            try {
                space(helper).storage().batch(Durability.IMMEDIATE, batch -> {
                    zones(helper).remove(id);
                    throw new IllegalStateException("not paid");
                });
            } catch (IllegalStateException expected) {
                helper.assertTrue("not paid".equals(expected.getMessage()), expected.toString());
            }
            helper.assertTrue(zones(helper).get(id).isPresent(), "the abandoned removal stayed");
            helper.assertTrue(SpaceServer.get().zoneProblems().isEmpty(), "problems " + SpaceServer.get().zoneProblems());
        } finally {
            zones(helper).restore(id);
        }
        helper.succeed();
    }

    /** Un type de zone modifie les conditions, dans un monde comme dans l'espace, à sa place parmi les autres zones. */
    @GameTest(template = "empty", batch = "zonesEnvironment")
    public static void aZoneTypeShapesTheEnvironment(GameTestHelper helper) {
        BlockPos at = spot(helper, 32);
        ServerLevel level = helper.getLevel();
        double before = here(helper, level, at).gravity();
        helper.assertTrue(before > 0, "no gravity here: " + before);
        Pose point = Pose.at(aroundHome(helper, 4.0e7, 0, 0));
        double radiation = space(helper).environment().at(point).radiation();
        Zone thick = zones(helper).create(THICK, inWorld(at), ZoneShapes.sphere(6), new CompoundTag());
        Zone out = zones(helper).create(THICK, inSpace(4.0e7, 0, 0),
                ZoneShapes.sphere(1.0e6), new CompoundTag());
        Zone[] under = new Zone[1];
        try {
            Environment inside = here(helper, level, at);
            helper.assertTrue(Math.abs(inside.gravity() - before / 2) < 1e-9 && inside.value(DUST).orElse(0) == 4,
                    "halved: " + inside.gravity() + " of " + before);
            under[0] = zones(helper).create(EnvironmentOverride.TYPE, inWorld(at), ZoneShapes.sphere(3), gravity(2));
            helper.assertTrue(here(helper, level, at).gravity() == 2, "the smaller override has the last word: "
                    + here(helper, level, at).gravity());
            zones(helper).setPriority(under[0].id(), -1);
            helper.assertTrue(here(helper, level, at).gravity() == 1, "half of the override: "
                    + here(helper, level, at).gravity());
        } finally {
            removeAll(helper, thick);
            if (under[0] != null) {
                removeAll(helper, under[0]);
            }
        }
        double shaped = space(helper).environment().at(point).radiation();
        removeAll(helper, out);
        helper.assertTrue(Math.abs(shaped - radiation - 7) < 1e-9, "in space: " + shaped + " after " + radiation);
        helper.assertTrue(here(helper, level, at).gravity() == before, "left behind");
        helper.succeed();
    }

    private static CompoundTag gravity(double value) {
        CompoundTag data = new CompoundTag();
        data.putDouble("gravity", value);
        return data;
    }

    private static Environment here(GameTestHelper helper, ServerLevel level, BlockPos at) {
        return space(helper).environment().at(level, at);
    }

    /** Une zone qui suit les cochons. */
    private static ZoneType herd() {
        return new ZoneType() {
            @Override
            public Id id() {
                return HERD;
            }

            @Override
            public boolean tracksEntities() {
                return true;
            }

            @Override
            public boolean tracks(Zone zone, Entity entity) {
                return entity.getType() == EntityType.PIG;
            }

            @Override
            public void onEntityEnter(Zone zone, Entity entity) {
                call("herd-enter", zone, entity.getUUID());
            }

            @Override
            public void onEntityLeave(Zone zone, Entity entity) {
                call("herd-leave", zone, entity.getUUID());
            }
        };
    }

    /** Une zone dont le type le demande suit les créatures : entrée, événement, sortie. Les autres les ignorent. */
    @GameTest(template = "empty", batch = "zoneHerd", timeoutTicks = 200)
    public static void aZoneTypeFollowsCreatures(GameTestHelper helper) {
        listen();
        ServerLevel level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        Zone[] zone = new Zone[1];
        Mob[] mobs = new Mob[2];
        helper.startSequence()
                .thenExecute(() -> {
                    zone[0] = zones(helper).create(HERD, EnvironmentApplyGameTests.inWorld(at), ZoneShapes.box(5, 5, 5),
                            new CompoundTag());
                    mobs[0] = EntityType.PIG.create(level);
                    mobs[1] = EntityType.COW.create(level);
                    for (Mob each : mobs) {
                        each.setNoAi(true);
                        each.setNoGravity(true);
                        each.moveTo(at.x, at.y, at.z, 0, 0);
                        level.addFreshEntity(each);
                    }
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    UUID pig = mobs[0].getUUID();
                    boolean in = zones(helper).occupants(zone[0]).equals(Set.of(pig));
                    zones(helper).remove(zone[0].id());
                    for (Mob each : mobs) {
                        each.discard();
                    }
                    helper.assertTrue(in, "the pig alone is inside");
                    String enter = "herd-enter:" + zone[0].id() + ":" + pig;
                    helper.assertTrue(CALLS.contains(enter) && CALLS.contains(enter.replace("enter", "leave")),
                            "the type heard " + CALLS);
                    helper.assertTrue(HEARD.contains("enter:" + zone[0].id() + ":" + pig + ":ENTITY"),
                            "the event: " + HEARD);
                })
                .thenSucceed();
    }

    private static ZoneType counting() {
        return new ZoneType() {
            @Override
            public Id id() {
                return COUNTING;
            }

            @Override
            public void onEnter(Zone zone, ServerPlayer player) {
                call("enter", zone, player.getUUID());
                if (zone.data().getBoolean("removeOnEnter")) {
                    SpaceApi.require(player.server).zones().remove(zone.id());
                }
            }

            @Override
            public void onEnter(Zone zone, Vessel vessel) {
                call("enter", zone, vessel.id());
            }

            @Override
            public void onLeave(Zone zone, ServerPlayer player) {
                call("leave", zone, player.getUUID());
            }

            @Override
            public void onLeave(Zone zone, Vessel vessel) {
                call("leave", zone, vessel.id());
            }

            @Override
            public void onTick(Zone zone, ServerPlayer player) {
                call("tick", zone, player.getUUID());
            }

            @Override
            public void onTick(Zone zone, Vessel vessel) {
                call("tick", zone, vessel.id());
            }

            @Override
            public boolean visibleTo(ServerPlayer player, Zone zone) {
                return !zone.data().getBoolean("hidden");
            }

            @Override
            public CompoundTag clientData(ServerPlayer player, Zone zone) {
                CompoundTag shown = new CompoundTag();
                shown.putString("Note", zone.data().getString("Note"));
                return shown;
            }
        };
    }

    private static ZoneType broken() {
        return new ZoneType() {
            @Override
            public Id id() {
                return BROKEN;
            }

            @Override
            public void onEnter(Zone zone, ServerPlayer player) {
                throw new IllegalStateException("broken enter");
            }

            @Override
            public void onTick(Zone zone, ServerPlayer player) {
                throw new IllegalStateException("broken tick");
            }

            @Override
            public void onLeave(Zone zone, ServerPlayer player) {
                throw new IllegalStateException("broken leave");
            }

            @Override
            public boolean visibleTo(ServerPlayer player, Zone zone) {
                throw new IllegalStateException("broken visibility");
            }
        };
    }

    private static void call(String what, Zone zone, UUID subject) {
        CALLS.add(what + ":" + zone.id() + ":" + subject);
    }

    private static void listen() {
        if (!listening) {
            listening = true;
            // La classe est dite : d'une lambda, le bus ne la devine pas.
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ZoneEnterEvent.class,
                    e -> HEARD.add("enter:" + e.zone().id() + ":" + e.subject() + ":" + e.kind()));
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ZoneLeaveEvent.class,
                    e -> HEARD.add("leave:" + e.zone().id() + ":" + e.subject() + ":" + e.kind()));
        }
    }

    private static int calls(String what, Zone zone, UUID subject) {
        String key = what + ":" + zone.id() + ":" + subject;
        return (int) CALLS.stream().filter(key::equals).count();
    }

    private static int heard(String what, Zone zone, UUID subject, SubjectKind kind) {
        String key = what + ":" + zone.id() + ":" + subject + ":" + kind;
        return (int) HEARD.stream().filter(key::equals).count();
    }

    // Les aides

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(server(helper));
    }

    private static ZoneService zones(GameTestHelper helper) {
        return space(helper).zones();
    }

    /** Un bloc à soi, au niveau de la mer, loin de tout. */
    private static BlockPos spot(GameTestHelper helper, int test) {
        return new BlockPos(FAR_X + test * 1000, helper.getLevel().getSeaLevel(), 0);
    }

    private static Anchor inWorld(BlockPos at) {
        return new Anchor(Ref.level(OVERWORLD), Motion.fixed(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5));
    }

    private static Anchor inSpace(double x, double y, double z) {
        return new Anchor(Ref.body(HOME), Motion.fixed(x, y, z));
    }

    private static SpacePos aroundHome(GameTestHelper helper, double x, double y, double z) {
        return space(helper).poseOf(Ref.body(HOME)).orElseThrow().position().plus(new Vec3d(x, y, z));
    }

    private static CompoundTag note(String note) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Note", note);
        return tag;
    }

    private static byte[] bytes(CompoundTag tag) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try {
            net.minecraft.nbt.NbtIo.write(tag, new java.io.DataOutputStream(out));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private static List<UUID> ids(Iterable<Zone> zones) {
        List<UUID> ids = new ArrayList<>();
        zones.forEach(zone -> ids.add(zone.id()));
        return ids;
    }

    private static void moveTo(ServerPlayer player, BlockPos pos) {
        player.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        server(helper).getPlayerList().remove(player);
    }

    private static void removeAll(GameTestHelper helper, Zone... zones) {
        for (Zone zone : zones) {
            if (zones(helper).get(zone.id()).isPresent()) {
                zones(helper).remove(zone.id());
            }
        }
    }

    private static SpaceRefusedException refused(GameTestHelper helper, Runnable action) {
        try {
            action.run();
        } catch (SpaceRefusedException e) {
            return e;
        }
        helper.fail("not refused");
        throw new AssertionError();
    }

    // Où elles sont

    @GameTest(template = "empty")
    public static void aZoneIsFoundAtItsPosition(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = spot(helper, 1);
        Zone local = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(5), note("local"));
        Zone far = zones(helper).create(COUNTING, inSpace(3e7, 0, 0), ZoneShapes.sphere(1000), new CompoundTag());
        try {
            helper.assertTrue(zones(helper).get(local.id()).map(z -> z.type().equals(COUNTING)
                    && z.data().getString("Note").equals("local") && z.shape().params().equals("{\"radius\":5.0}")
                    && z.anchor().equals(local.anchor())).orElse(false), "not read back: " + zones(helper).get(local.id()));
            helper.assertTrue(ids(zones(helper).all()).containsAll(List.of(local.id(), far.id())), "not in all()");
            helper.assertTrue(ids(zones(helper).at(level, at)).contains(local.id()), "not found at its block");
            helper.assertTrue(ids(zones(helper).at(level, at.offset(5, 0, 0))).contains(local.id()), "edge");
            helper.assertTrue(!ids(zones(helper).at(level, at.offset(10, 0, 0))).contains(local.id()), "too far");
            ServerLevel nether = server(helper).getLevel(Level.NETHER);
            helper.assertTrue(!ids(zones(helper).at(nether, at)).contains(local.id()), "found in another world");
            helper.assertTrue(ids(zones(helper).at(aroundHome(helper, 3e7 + 999, 0, 0))).contains(far.id()),
                    "not found in space");
            helper.assertTrue(!ids(zones(helper).at(aroundHome(helper, 3e7 + 1001, 0, 0))).contains(far.id()),
                    "too far in space");
        } finally {
            removeAll(helper, local, far);
        }
        helper.assertTrue(zones(helper).get(local.id()).isEmpty() && zones(helper).at(level, at).isEmpty(),
                "still there once removed");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void zonesHereListsEveryOverlap(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = spot(helper, 2);
        Zone big = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.box(100, 100, 100), new CompoundTag());
        Zone small = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(3), new CompoundTag());
        Zone outer = zones(helper).create(COUNTING, inSpace(4e7, 0, 0), ZoneShapes.sphere(2000), new CompoundTag());
        Zone inner = zones(helper).create(COUNTING, inSpace(4e7, 0, 0), ZoneShapes.sphere(20), new CompoundTag());
        try {
            List<UUID> here = ids(zones(helper).at(level, at));
            helper.assertTrue(here.equals(List.of(small.id(), big.id())), "smallest first, both: " + here);
            List<UUID> there = ids(zones(helper).at(aroundHome(helper, 4e7, 0, 0)));
            helper.assertTrue(there.equals(List.of(inner.id(), outer.id())), "smallest first, both: " + there);
        } finally {
            removeAll(helper, big, small, outer, inner);
        }
        helper.succeed();
    }

    // Qui est dedans

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aPlayerEnteringAndLeavingFiresEachEventOnce(GameTestHelper helper) {
        listen();
        BlockPos at = spot(helper, 3);
        ServerPlayer player = TestPlayers.connected(helper);
        UUID who = player.getUUID();
        moveTo(player, at.offset(50, 0, 0));
        Zone zone = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(5), new CompoundTag());
        int[] ticks = new int[1];
        helper.startSequence()
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(calls("enter", zone, who) == 0, "entered from outside");
                    moveTo(player, at);
                })
                .thenWaitUntil(() -> helper.assertTrue(calls("enter", zone, who) >= 1, "never entered"))
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(calls("enter", zone, who) == 1 && calls("leave", zone, who) == 0,
                            "once: " + calls("enter", zone, who) + " " + calls("leave", zone, who));
                    helper.assertTrue(heard("enter", zone, who, SubjectKind.PLAYER) == 1, "event: " + HEARD);
                    helper.assertTrue(calls("tick", zone, who) >= 2, "not ticked: " + calls("tick", zone, who));
                    helper.assertTrue(zones(helper).occupants(zone).contains(who), "not an occupant");
                    moveTo(player, at.offset(50, 0, 0));
                })
                .thenWaitUntil(() -> helper.assertTrue(calls("leave", zone, who) >= 1, "never left"))
                .thenExecute(() -> ticks[0] = calls("tick", zone, who))
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(calls("enter", zone, who) == 1 && calls("leave", zone, who) == 1, "once");
                    helper.assertTrue(heard("leave", zone, who, SubjectKind.PLAYER) == 1, "event: " + HEARD);
                    helper.assertTrue(calls("tick", zone, who) == ticks[0], "still ticked outside");
                    helper.assertTrue(!zones(helper).occupants(zone).contains(who), "still an occupant");
                    moveTo(player, at);
                })
                .thenWaitUntil(() -> helper.assertTrue(calls("enter", zone, who) == 2, "no second entry"))
                .thenExecute(() -> player.setHealth(0))
                .thenWaitUntil(() -> helper.assertTrue(calls("leave", zone, who) == 2, "a dead player stays in"))
                .thenExecute(() -> player.setHealth(20))
                .thenWaitUntil(() -> helper.assertTrue(calls("enter", zone, who) == 3, "no third entry"))
                .thenExecute(() -> {
                    leave(helper, player);
                    helper.assertTrue(calls("leave", zone, who) == 3, "disconnected but still in");
                    helper.assertTrue(!zones(helper).occupants(zone).contains(who), "still an occupant");
                    removeAll(helper, zone);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aVesselEnteringAZoneFiresItsEvent(GameTestHelper helper) {
        listen();
        SpaceService space = space(helper);
        BlockPos ground = spot(helper, 4);
        Zone sky = zones(helper).create(COUNTING, inSpace(5e7, 0, 0), ZoneShapes.sphere(1000), new CompoundTag());
        Zone land = zones(helper).create(COUNTING, inWorld(ground), ZoneShapes.sphere(5), new CompoundTag());
        Vessel ship = space.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
        Vessel other = space.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
        space.vessels().release(ship.id(), inSpace(5e7, 0, 0));
        space.vessels().land(other.id(), HOME, Surface.MAIN,
                new WorldPos(OVERWORLD, new Vec3d(ground.getX() + 0.5, ground.getY(), ground.getZ() + 0.5),
                        Quat.IDENTITY));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(calls("enter", sky, ship.id()) >= 1
                        && calls("enter", land, other.id()) >= 1, "never entered " + CALLS))
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(calls("enter", sky, ship.id()) == 1 && calls("enter", land, other.id()) == 1,
                            "once");
                    helper.assertTrue(heard("enter", sky, ship.id(), SubjectKind.VESSEL) == 1, "event: " + HEARD);
                    helper.assertTrue(zones(helper).occupants(sky).equals(java.util.Set.of(ship.id())),
                            "occupants: " + zones(helper).occupants(sky));
                    helper.assertTrue(calls("tick", sky, ship.id()) >= 2, "not ticked");
                    space.vessels().release(ship.id(), inSpace(5.5e7, 0, 0));
                    space.vessels().remove(other.id());
                })
                .thenWaitUntil(() -> helper.assertTrue(calls("leave", sky, ship.id()) == 1
                        && calls("leave", land, other.id()) == 1, "never left " + CALLS))
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(zones(helper).occupants(sky).isEmpty()
                            && zones(helper).occupants(land).isEmpty(), "still occupied");
                    space.vessels().remove(ship.id());
                    removeAll(helper, sky, land);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aMovingZoneDoesNotFireTwice(GameTestHelper helper) {
        BlockPos at = spot(helper, 5);
        ServerPlayer player = TestPlayers.connected(helper);
        UUID who = player.getUUID();
        moveTo(player, at);
        Zone zone = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(20), new CompoundTag());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(calls("enter", zone, who) >= 1, "never entered"))
                .thenExecute(() -> zones(helper).move(zone.id(), inWorld(at.offset(3, 0, 0))))
                .thenIdle(15)
                .thenExecute(() -> zones(helper).move(zone.id(), inWorld(at.offset(-3, 0, 2))))
                .thenIdle(15)
                .thenExecute(() -> zones(helper).setShape(zone.id(), ZoneShapes.box(30, 30, 30)))
                .thenIdle(25)
                .thenExecute(() -> {
                    helper.assertTrue(calls("enter", zone, who) == 1 && calls("leave", zone, who) == 0,
                            "fired again while still inside: " + CALLS);
                    helper.assertTrue(zones(helper).get(zone.id()).orElseThrow().anchor()
                            .equals(inWorld(at.offset(-3, 0, 2))), "not moved");
                    zones(helper).move(zone.id(), inWorld(at.offset(100, 0, 0)));
                })
                .thenWaitUntil(() -> helper.assertTrue(calls("leave", zone, who) == 1, "moved away but still in"))
                .thenExecute(() -> {
                    removeAll(helper, zone);
                    leave(helper, player);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aZoneFollowsItsAnchor(GameTestHelper helper) {
        SpaceService space = space(helper);
        Vessel carrier = space.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
        Vessel other = space.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
        space.vessels().release(carrier.id(), inSpace(6e7, 0, 0));
        space.vessels().release(other.id(), inSpace(6e7, 50, 0));
        Zone zone = zones(helper).create(COUNTING, new Anchor(carrier.ref(), Motion.still()), ZoneShapes.sphere(100),
                new CompoundTag());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(calls("enter", zone, other.id()) == 1, "never entered"))
                .thenExecute(() -> space.vessels().release(carrier.id(), inSpace(6.1e7, 0, 0)))
                .thenWaitUntil(() -> helper.assertTrue(calls("leave", zone, other.id()) == 1,
                        "the zone stayed behind"))
                .thenExecute(() -> {
                    helper.assertTrue(ids(zones(helper).at(aroundHome(helper, 6.1e7, 0, 0))).contains(zone.id()),
                            "not where its anchor is");
                    space.vessels().release(other.id(), inSpace(6.1e7, 0, 30));
                })
                .thenWaitUntil(() -> helper.assertTrue(calls("enter", zone, other.id()) == 2, "no second entry"))
                .thenExecute(() -> space.vessels().remove(carrier.id()))
                .thenWaitUntil(() -> helper.assertTrue(calls("leave", zone, other.id()) == 2,
                        "a zone without its anchor still holds"))
                .thenExecute(() -> {
                    helper.assertTrue(zones(helper).get(zone.id()).isPresent(), "removed with its anchor");
                    space.vessels().remove(other.id());
                    removeAll(helper, zone);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aZoneAroundALandedVesselStaysNearIt(GameTestHelper helper) {
        SpaceService space = space(helper);
        BlockPos ground = spot(helper, 15);
        Vessel carrier = space.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
        space.vessels().land(carrier.id(), HOME, Surface.MAIN,
                new WorldPos(OVERWORLD, new Vec3d(ground.getX() + 0.5, ground.getY(), ground.getZ() + 0.5),
                        Quat.IDENTITY));
        ServerPlayer player = TestPlayers.connected(helper);
        UUID who = player.getUUID();
        moveTo(player, ground.offset(3, 0, 0));
        Zone zone = zones(helper).create(COUNTING, new Anchor(carrier.ref(), Motion.still()), ZoneShapes.sphere(5),
                new CompoundTag());
        helper.assertTrue(ids(zones(helper).at(helper.getLevel(), ground.offset(3, 0, 0))).contains(zone.id()),
                "not around the landed vessel");
        helper.assertTrue(!ids(zones(helper).at(helper.getLevel(), ground.offset(50, 0, 0))).contains(zone.id()),
                "it covers the whole body");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(calls("enter", zone, who) == 1
                        && calls("enter", zone, carrier.id()) == 1, "never entered " + CALLS))
                .thenExecute(() -> moveTo(player, ground.offset(50, 0, 0)))
                .thenWaitUntil(() -> helper.assertTrue(calls("leave", zone, who) == 1, "still in, far away"))
                .thenExecute(() -> {
                    removeAll(helper, zone);
                    space.vessels().remove(carrier.id());
                    leave(helper, player);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "zonesHooks", timeoutTicks = 200)
    public static void aZoneRemovedByItsOwnHookDoesNotBreakTheSample(GameTestHelper helper) {
        BlockPos at = spot(helper, 6);
        ServerPlayer player = TestPlayers.connected(helper);
        UUID who = player.getUUID();
        moveTo(player, at);
        CompoundTag once = new CompoundTag();
        once.putBoolean("removeOnEnter", true);
        Zone gone = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(3), once);
        Zone stays = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(5), new CompoundTag());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(calls("tick", stays, who) >= 2, "the sample stopped"))
                .thenExecute(() -> {
                    helper.assertTrue(zones(helper).get(gone.id()).isEmpty(), "not removed");
                    helper.assertTrue(calls("enter", gone, who) == 1 && calls("leave", gone, who) == 1
                            && calls("tick", gone, who) == 0, "after its removal: " + CALLS);
                    removeAll(helper, stays);
                    helper.assertTrue(calls("leave", stays, who) == 1, "removed without a leave");
                    leave(helper, player);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void aTypeThatThrowsIsLoggedAndDoesNotBreakTheTick(GameTestHelper helper) {
        listen();
        BlockPos at = spot(helper, 7);
        ServerPlayer player = TestPlayers.connected(helper);
        UUID who = player.getUUID();
        moveTo(player, at);
        Zone bad = zones(helper).create(BROKEN, inWorld(at), ZoneShapes.sphere(3), new CompoundTag());
        Zone good = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(5), new CompoundTag());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(calls("tick", good, who) >= 3, "the good zone stopped"))
                .thenExecute(() -> {
                    helper.assertTrue(heard("enter", bad, who, SubjectKind.PLAYER) == 1, "no event: " + HEARD);
                    helper.assertTrue(zones(helper).occupants(bad).contains(who), "not an occupant");
                    SpaceServer.get().syncView(player);
                    removeAll(helper, bad, good);
                    leave(helper, player);
                })
                .thenSucceed();
    }

    // La sauvegarde

    @GameTest(template = "empty", batch = "zonesRestart", timeoutTicks = 200)
    public static void aZoneSurvivesARestart(GameTestHelper helper) {
        BlockPos at = spot(helper, 8);
        Zone made = zones(helper).create(Owner.team("zoners"), COUNTING, inWorld(at),
                ZoneShapes.box(new Vec3d(-1, -1, -2), new Vec3d(3, 4, 5)), note("kept"));
        SpaceServer.get().restartZones();
        Zone back = zones(helper).get(made.id()).orElse(null);
        helper.assertTrue(back != null, "gone after a restart");
        helper.assertTrue(back.type().equals(COUNTING) && back.anchor().equals(made.anchor())
                && back.shape().type().equals(ZoneShapes.BOX) && back.shape().params().equals(made.shape().params())
                && back.data().equals(note("kept")) && back.owner().equals(made.owner()),
                "changed by a restart: " + back.anchor() + " " + back.shape().params() + " " + back.data());
        helper.assertTrue(SpaceServer.get().zoneProblems().isEmpty(), "problems: " + SpaceServer.get().zoneProblems());
        ServerPlayer player = TestPlayers.connected(helper);
        moveTo(player, at);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(calls("enter", back, player.getUUID()) == 1, "never entered"))
                .thenExecute(() -> {
                    removeAll(helper, back);
                    leave(helper, player);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "zonesRemovedType", timeoutTicks = 200)
    public static void aTypeRemovedByAModKeepsTheZoneAndSuspendsItsEffects(GameTestHelper helper) {
        BlockPos at = spot(helper, 9);
        ZoneRecord gone = new ZoneRecord(UUID.randomUUID(), new Id("gone", "zone"), inWorld(at), ZoneShapes.SPHERE,
                "{\"radius\":5.0}", 0, new Blob(2, bytes(note("old"))),
                null);
        new ZoneRegistry(SpaceServer.get().simulation().store(), law -> 0, type -> true).add(gone, -1, -1);
        SpaceServer.get().restartZones();
        ServerPlayer player = TestPlayers.connected(helper);
        moveTo(player, at);
        helper.startSequence()
                .thenIdle(30)
                .thenExecute(() -> {
                    Zone kept = zones(helper).get(gone.id()).orElse(null);
                    helper.assertTrue(kept != null && kept.data().equals(note("old")) && kept.dataVersion() == 2,
                            "not kept as it was: " + kept);
                    helper.assertTrue(ids(zones(helper).at(helper.getLevel(), at)).contains(gone.id()), "not found");
                    helper.assertTrue(zones(helper).occupants(kept).isEmpty(), "it still has effects");
                    helper.assertTrue(!HEARD.stream().anyMatch(line -> line.contains(gone.id().toString())),
                            "events: " + HEARD);
                    helper.assertTrue(SpaceServer.get().zoneProblems().stream()
                            .anyMatch(line -> line.contains("gone:zone")), "not reported");
                    try {
                        zones(helper).setData(gone.id(), new CompoundTag());
                        helper.fail("data of an absent type replaced");
                    } catch (IllegalArgumentException expected) {
                        // Le type n'est pas là pour dire ce que valent ses données.
                    }
                    zones(helper).remove(gone.id());
                    helper.assertTrue(zones(helper).get(gone.id()).isEmpty(), "not removable");
                    SpaceServer.get().restartZones();
                    helper.assertTrue(SpaceServer.get().zoneProblems().isEmpty(), "problems after removal");
                    leave(helper, player);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "zonesReload", timeoutTicks = 300)
    public static void aDataPackZoneIsLoadedAndAGameZoneSurvivesAReload(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        List<String> usual = new ArrayList<>(server.getPackRepository().getSelectedIds());
        Zone fromPack = zones(helper).all().stream().filter(z -> z.data().getString("Note").equals("pack")).findFirst()
                .orElse(null);
        helper.assertTrue(fromPack != null, "the data pack zone is missing");
        helper.assertTrue(fromPack.shape().type().equals(ZoneShapes.BOX) && fromPack.data().getDouble("Dose") == 2.5,
                "read wrong: " + fromPack.shape().params() + " " + fromPack.data());
        helper.assertTrue(ids(zones(helper).at(helper.getLevel(), new BlockPos(700_000, 64, 0))).contains(fromPack.id()),
                "not where the file puts it");
        Zone made = zones(helper).create(COUNTING, inWorld(spot(helper, 10)), ZoneShapes.sphere(2), note("game"));
        Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve("essai_zones");
        Path extra = pack.resolve("data/essai/eriniumspace/zones/cloud.json");
        try {
            write(pack.resolve("pack.mcmeta"), "{\"pack\": {\"pack_format\": 15, \"description\": \"essai\"}}");
            write(extra, "{\"format\":1,\"type\":\"" + COUNTING + "\",\"anchor\":{\"around\":{\"kind\":"
                    + "\"eriniumspace:body\",\"key\":\"eriniumspace:home\"}},\"shape\":{\"type\":"
                    + "\"eriniumspace:sphere\",\"params\":{\"radius\":7}},\"data\":{\"Note\":\"cloud\"},\"priority\":-3}");
            server.getPackRepository().reload();
            List<String> with = new ArrayList<>(usual);
            with.add("file/essai_zones");
            server.reloadResources(with).join();
            helper.assertTrue(zones(helper).all().stream().anyMatch(z -> z.data().getString("Note").equals("cloud")
                    && z.priority() == -3), "the new data pack zone is missing, or its priority");
            helper.assertTrue(zones(helper).get(fromPack.id()).isPresent(), "the pack zone changed its identifier");
            helper.assertTrue(zones(helper).get(made.id()).isPresent(), "the game zone did not survive the reload");

            server.reloadResources(usual).join();
            helper.assertTrue(zones(helper).all().stream().noneMatch(z -> z.data().getString("Note").equals("cloud")),
                    "still there without its pack");
            helper.assertTrue(zones(helper).get(made.id()).map(z -> z.data().equals(note("game"))).orElse(false),
                    "the game zone did not survive the reload");
        } finally {
            delete(extra);
            delete(pack.resolve("pack.mcmeta"));
            removeAll(helper, made);
        }
        helper.succeed();
    }

    private static void write(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @GameTest(template = "empty", batch = "zonesBatch")
    public static void aZoneWithAnAbandonedBatchIsRestored(GameTestHelper helper) {
        BlockPos at = spot(helper, 11);
        Zone removed = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(2), note("removed"));
        Zone moved = zones(helper).create(COUNTING, inWorld(at.offset(20, 0, 0)), ZoneShapes.sphere(2), note("moved"));
        UUID[] made = new UUID[1];
        try {
            space(helper).storage().batch(Durability.IMMEDIATE, batch -> {
                zones(helper).remove(removed.id());
                made[0] = zones(helper).create(COUNTING, inWorld(at.offset(40, 0, 0)), ZoneShapes.sphere(2),
                        new CompoundTag()).id();
                zones(helper).move(moved.id(), inWorld(at.offset(60, 0, 0)));
                throw new IllegalStateException("not paid");
            });
        } catch (IllegalStateException expected) {
            helper.assertTrue("not paid".equals(expected.getMessage()), expected.toString());
        }
        helper.assertTrue(made[0] != null, "nothing was made");
        helper.assertTrue(zones(helper).get(removed.id()).isPresent(), "the removed zone did not come back");
        helper.assertTrue(zones(helper).get(made[0]).isEmpty(), "the zone made in the batch is still there");
        helper.assertTrue(zones(helper).get(moved.id()).map(z -> z.anchor().equals(moved.anchor())).orElse(false),
                "the moved zone did not go back");
        SpaceServer.get().restartZones();
        helper.assertTrue(zones(helper).get(removed.id()).isPresent() && zones(helper).get(made[0]).isEmpty()
                && SpaceServer.get().zoneProblems().isEmpty(), "what was saved differs");
        removeAll(helper, removed, moved);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zonesLimits")
    public static void theLimitsAreEnforced(GameTestHelper helper) {
        Owner owner = Owner.team("limited");
        Settings.hold(SpaceConfig.ZONES_PER_OWNER, 2);
        List<Zone> made = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    for (int i = 0; i < 2; i++) {
                        made.add(zones(helper).create(owner, COUNTING, inSpace(7e7, i * 100, 0), ZoneShapes.sphere(1),
                                new CompoundTag()));
                    }
                    helper.assertTrue(refused(helper, () -> zones(helper).create(owner, COUNTING, inSpace(7e7, 0, 0),
                            ZoneShapes.sphere(1), new CompoundTag())).reason()
                            .equals(SpaceRefusedException.LIMIT_REACHED), "a third one for this owner");
                    made.add(zones(helper).create(Owner.team("other"), COUNTING, inSpace(7e7, 300, 0),
                            ZoneShapes.sphere(1), new CompoundTag()));
                    Settings.hold(SpaceConfig.ZONES_TOTAL, game(helper));
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertTrue(refused(helper, () -> zones(helper).create(COUNTING, inSpace(7e7, 400, 0),
                            ZoneShapes.sphere(1), new CompoundTag())).reason()
                            .equals(SpaceRefusedException.LIMIT_REACHED), "above maxTotal");
                    Settings.reset();
                    removeAll(helper, made.toArray(Zone[]::new));
                })
                .thenSucceed();
    }

    /** Les zones créées en jeu, celles des data packs à part. */
    private static int game(GameTestHelper helper) {
        return (int) zones(helper).all().stream().filter(z -> !z.data().getString("Note").equals("pack")).count();
    }

    // La commande

    /** Ce que la commande répond à une source de ce niveau, posée à ce bloc du monde principal. */
    /** Toutes les pages de la liste : les zones d'autres essais peuvent repousser la sienne plus loin. */
    private static String everyPage(Ear ear) {
        StringBuilder said = new StringBuilder(ear.ask(2, "space zone list"));
        for (int page = 2; said.indexOf("(/space zone list " + page + ")") >= 0; page++) {
            said.append('\n').append(ear.ask(2, "space zone list " + page));
        }
        return said.toString();
    }

    static final class Ear implements CommandSource {
        private final List<String> said = new ArrayList<>();
        private final MinecraftServer server;
        private final Vec3 at;

        Ear(GameTestHelper helper, BlockPos at) {
            this.server = server(helper);
            this.at = new Vec3(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
        }

        String ask(int permission, String command) {
            said.clear();
            server.getCommands().performPrefixedCommand(new CommandSourceStack(this, at, Vec2.ZERO, server.overworld(),
                    permission, "zones", Component.literal("zones"), server, null), command);
            return String.join("\n", said);
        }

        @Override
        public void sendSystemMessage(Component message) {
            said.add(message.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    @GameTest(template = "empty", batch = "zonesCommand")
    public static void aClientCannotCreateAZone(GameTestHelper helper) {
        BlockPos at = spot(helper, 12);
        Ear ear = new Ear(helper, at);
        String create = "space zone create " + COUNTING + " sphere 4";
        for (int permission : new int[] {0, 2}) {
            ear.ask(permission, create);
            helper.assertTrue(zones(helper).at(helper.getLevel(), at).isEmpty(),
                    "created by a source of level " + permission);
        }
        ear.ask(3, create);
        List<Zone> made = zones(helper).at(helper.getLevel(), at);
        helper.assertTrue(made.size() == 1 && made.get(0).type().equals(COUNTING)
                && made.get(0).anchor().equals(inWorld(at))
                && made.get(0).shape().params().equals("{\"radius\":4.0}"), "created: " + ids(made));
        String id = made.get(0).id().toString();
        String listed = everyPage(ear);
        helper.assertTrue(listed.contains(id), "list: " + listed);
        helper.assertTrue(!ear.ask(0, "space zone list").contains(id), "listed to anyone");
        String info = ear.ask(2, "space zone info " + id);
        helper.assertTrue(info.contains(COUNTING.toString()) && info.contains("sphere"), "info: " + info);
        ear.ask(2, "space zone remove " + id);
        helper.assertTrue(zones(helper).get(made.get(0).id()).isPresent(), "removed by level 2");
        BlockPos there = at.offset(30, 0, 0);
        ear.ask(3, "space zone move " + id + " " + there.getX() + " " + there.getY() + " " + there.getZ());
        helper.assertTrue(ids(zones(helper).at(helper.getLevel(), there)).contains(made.get(0).id()), "not moved");
        ear.ask(3, "space zone remove " + id);
        helper.assertTrue(zones(helper).get(made.get(0).id()).isEmpty(), "not removed");
        ear.ask(3, "space zone create " + COUNTING + " box 2 4 6");
        made = zones(helper).at(helper.getLevel(), at);
        helper.assertTrue(made.size() == 1 && made.get(0).shape().type().equals(ZoneShapes.BOX), "box: " + ids(made));
        removeAll(helper, made.toArray(Zone[]::new));
        helper.succeed();
    }

    // Les clients

    @GameTest(template = "empty", batch = "zonesSync")
    public static void theClientKnowsTheZonesItMaySee(GameTestHelper helper) {
        SpaceService space = space(helper);
        BlockPos at = spot(helper, 13);
        ServerPlayer player = TestPlayers.connected(helper);
        ClientView client = new ClientView(bytes -> {
        }, space::time);
        Zone shown = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(3), note("shown"));
        Zone around = zones(helper).create(Owner.player(player.getUUID()), COUNTING, inSpace(8e7, 0, 0),
                ZoneShapes.sphere(9), note("around"));
        CompoundTag secret = note("secret");
        secret.putBoolean("hidden", true);
        Zone hidden = zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(3), secret);
        SpaceServer.get().syncView(player);
        SyncGameTests.received(player).views().forEach(client::receive);
        List<UUID> seen = client.zones().stream().map(ZoneView::id).toList();
        helper.assertTrue(seen.contains(shown.id()) && seen.contains(around.id()) && !seen.contains(hidden.id()),
                "seen: " + seen);
        ZoneView view = client.zones().stream().filter(z -> z.id().equals(around.id())).findFirst().orElseThrow();
        // Le fil écrit le numéro de version des lois : la place se compare sans lui.
        helper.assertTrue(view.type().equals(COUNTING) && view.anchor().around().equals(around.anchor().around())
                && view.anchor().motion().params().equals(around.anchor().motion().params())
                && view.shapeType().equals(ZoneShapes.SPHERE) && view.shapeParams().equals("{\"radius\":9.0}")
                && view.shape().map(s -> s.boundingRadius() == 9).orElse(false)
                && view.clientData().getString("Note").equals("around")
                && view.owner().equals(around.owner()), "arrived wrong: " + view.shapeParams() + view.clientData());
        removeAll(helper, shown);
        SpaceServer.get().syncView(player);
        SyncGameTests.received(player).views().forEach(client::receive);
        helper.assertTrue(client.zones().stream().noneMatch(z -> z.id().equals(shown.id())), "not withdrawn");
        removeAll(helper, around, hidden);
        leave(helper, player);
        helper.succeed();
    }

    // Le coût

    @GameTest(template = "empty", batch = "zonesCost", timeoutTicks = 200)
    public static void queryCostWithAThousandZonesIsMeasured(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = spot(helper, 14);
        List<Zone> made = new ArrayList<>();
        space(helper).storage().batch(Durability.IMMEDIATE, batch -> {
            for (int i = 0; i < 1000; i++) {
                made.add(zones(helper).create(COUNTING, inSpace(i * 100.0, 9e7, 0), ZoneShapes.sphere(10),
                        new CompoundTag()));
            }
            made.add(zones(helper).create(COUNTING, inWorld(at), ZoneShapes.sphere(3), new CompoundTag()));
        });
        ServerPlayer player = TestPlayers.connected(helper);
        moveTo(player, at);
        helper.assertTrue(ids(zones(helper).at(level, at)).equals(List.of(made.get(1000).id())), "wrong zones");
        int rounds = 200;
        for (int i = 0; i < rounds; i++) {
            zones(helper).at(level, at);
            SpaceServer.get().sampleZones();
        }
        long start = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            zones(helper).at(level, at);
        }
        long query = (System.nanoTime() - start) / rounds;
        start = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            SpaceServer.get().sampleZones();
        }
        long sample = (System.nanoTime() - start) / rounds;
        EriniumSpace.LOGGER.info("zones measured: 1001 zones, at() {} us, one sample with {} players {} us",
                query / 1000, server(helper).getPlayerList().getPlayerCount(), sample / 1000);
        helper.assertTrue(zones(helper).occupants(made.get(1000)).contains(player.getUUID()), "the sample missed the player");
        leave(helper, player);
        space(helper).storage().batch(Durability.IMMEDIATE, batch -> made.forEach(z -> zones(helper).remove(z.id())));
        helper.succeed();
    }

    // Relecture du lot 4 : points 2, 8 et 11

    private static Anchor inNether(double x, double y, double z) {
        return new Anchor(Ref.level(new Id("minecraft", "the_nether")), Motion.fixed(x, y, z));
    }

    private static CompoundTag pressure(double kpa) {
        CompoundTag data = new CompoundTag();
        data.putDouble("pressure", kpa);
        return data;
    }

    /** Une recherche ne regarde que les zones proches : ni celles des autres mondes, ni les lointaines. */
    @GameTest(template = "empty", batch = "zonesIndex", timeoutTicks = 400)
    public static void aQueryLooksOnlyAtTheZonesNearIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = spot(helper, 20);
        List<Zone> made = new ArrayList<>();
        space(helper).storage().batch(Durability.IMMEDIATE, batch -> {
            for (int i = 0; i < 200; i++) {
                made.add(zones(helper).create(fr.eriniumgroup.space.api.environment.EnvironmentOverride.TYPE,
                        inNether(i * 100, 64, 0), ZoneShapes.sphere(10), pressure(1)));
                made.add(zones(helper).create(fr.eriniumgroup.space.api.environment.EnvironmentOverride.TYPE,
                        inWorld(at.offset(0, 0, 1000 + i * 100)), ZoneShapes.sphere(10), pressure(1)));
                made.add(zones(helper).create(COUNTING, inWorld(at.offset(1000 + i * 100, 0, 0)), ZoneShapes.sphere(10),
                        new CompoundTag()));
            }
        });
        Zone near = zones(helper).create(fr.eriniumgroup.space.api.environment.EnvironmentOverride.TYPE, inWorld(at),
                ZoneShapes.sphere(3), pressure(50));
        made.add(near);
        ServerPlayer player = TestPlayers.connected(helper);
        moveTo(player, at);
        try {
            long before = SpaceServer.get().zonesExamined();
            List<UUID> here = ids(zones(helper).at(level, at));
            long query = SpaceServer.get().zonesExamined() - before;
            before = SpaceServer.get().zonesExamined();
            double felt = space(helper).environment().at(level, at.above()).pressure();
            long environment = SpaceServer.get().zonesExamined() - before;
            before = SpaceServer.get().zonesExamined();
            SpaceServer.get().sampleZones();
            long sample = SpaceServer.get().zonesExamined() - before;
            int subjects = server(helper).getPlayerList().getPlayerCount() + space(helper).vessels().all().size();
            helper.assertTrue(here.equals(List.of(near.id())) && felt == 50, "found " + here + ", felt " + felt);
            helper.assertTrue(query <= 10, "one query looked at " + query + " of 601 zones");
            helper.assertTrue(environment <= 10, "one environment looked at " + environment + " of 601 zones");
            helper.assertTrue(sample <= 10L * subjects, "one sample of " + subjects + " looked at " + sample);
        } finally {
            leave(helper, player);
            space(helper).storage().batch(Durability.IMMEDIATE,
                    batch -> made.forEach(z -> zones(helper).remove(z.id())));
        }
        helper.succeed();
    }

    /** Ce que la recherche ne doit pas manquer : bords de chunk, coordonnées négatives, grandes zones, zones mobiles. */
    @GameTest(template = "empty", batch = "zonesIndexEdges")
    public static void noZoneIsMissedAtChunkEdges(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ZoneService zones = zones(helper);
        Zone edge = zones.create(COUNTING, inWorld(new BlockPos(-700_017, 100, -33)), ZoneShapes.sphere(20),
                new CompoundTag());
        Zone large = zones.create(COUNTING, inWorld(new BlockPos(-750_000, 100, 0)), ZoneShapes.box(40_000, 40, 40),
                new CompoundTag());
        Zone turning = zones.create(COUNTING, new Anchor(Ref.level(OVERWORLD), Motion.kepler(
                new fr.eriniumgroup.space.core.orbits.OrbitElements(0.001, 0, 0, 0, 0, 0, 1e9))),
                ZoneShapes.sphere(5), new CompoundTag());
        try {
            for (int dx : new int[] {-20, -16, -1, 0, 1, 15, 16, 19}) {
                helper.assertTrue(ids(zones.at(level, new BlockPos(-700_017 + dx, 100, -33))).contains(edge.id()),
                        "missed at x + " + dx);
                helper.assertTrue(ids(zones.at(level, new BlockPos(-700_017, 100, -33 + dx))).contains(edge.id()),
                        "missed at z + " + dx);
            }
            helper.assertTrue(!ids(zones.at(level, new BlockPos(-700_017 + 22, 100, -33))).contains(edge.id()),
                    "found too far");
            helper.assertTrue(ids(zones.at(level, new BlockPos(-750_000 + 19_990, 100, 0))).contains(large.id())
                    && ids(zones.at(level, new BlockPos(-750_000 - 19_990, 100, 0))).contains(large.id()),
                    "the large zone is missed at its ends");
            helper.assertTrue(ids(zones.at(level, new BlockPos(0, 0, 0))).contains(turning.id())
                    && !ids(zones.at(level, new BlockPos(100, 0, 0))).contains(turning.id()),
                    "the moving zone is not where it is");
            // Déplacée, elle est trouvée à sa nouvelle place et plus à l'ancienne.
            zones.move(edge.id(), inWorld(new BlockPos(-700_317, 100, -33)));
            helper.assertTrue(ids(zones.at(level, new BlockPos(-700_317, 100, -33))).contains(edge.id())
                    && !ids(zones.at(level, new BlockPos(-700_017, 100, -33))).contains(edge.id()), "not moved");
        } finally {
            removeAll(helper, edge, large, turning);
        }
        helper.succeed();
    }

    /** Le coût des conditions là où les volumes sont nombreux : écrit, pas jugé. */
    @GameTest(template = "empty", batch = "zonesIndexCost", timeoutTicks = 400)
    public static void theCostOfTheEnvironmentAmongAThousandZonesIsWritten(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = spot(helper, 22);
        List<Zone> made = new ArrayList<>();
        space(helper).storage().batch(Durability.IMMEDIATE, batch -> {
            for (int i = 0; i < 1000; i++) {
                made.add(zones(helper).create(fr.eriniumgroup.space.api.environment.EnvironmentOverride.TYPE,
                        inWorld(at.offset(i % 40 * 25, 0, i / 40 * 25)), ZoneShapes.sphere(4), pressure(1 + i % 7)));
            }
        });
        try {
            long[] spent = new long[2];
            int inside = 0;
            for (int round = 0; round < 2; round++) {
                long start = System.nanoTime();
                for (int i = 0; i < 768; i++) {
                    // Jamais deux fois le même bloc : la mémoire des conditions ne sert pas.
                    var felt = space(helper).environment().at(level,
                            at.offset(i % 40 * 25 + round, 0, i / 40 * 25 + i % 3));
                    inside += felt.pressure() > 0 ? 1 : 0;
                }
                spent[round] = System.nanoTime() - start;
            }
            long start = System.nanoTime();
            for (int i = 0; i < 20; i++) {
                SpaceServer.get().sampleZones();
            }
            EriniumSpace.LOGGER.info("zones cost: 768 environments among 1000 zones, {} ms then {} ms; one sample {} us",
                    spent[0] / 1_000_000, spent[1] / 1_000_000, (System.nanoTime() - start) / 20 / 1000);
            helper.assertTrue(inside == 1536, "inside " + inside + " of 1536");
        } finally {
            space(helper).storage().batch(Durability.IMMEDIATE,
                    batch -> made.forEach(z -> zones(helper).remove(z.id())));
        }
        helper.succeed();
    }

    /** La forme d'une zone de conditions propres ne part chez les clients que si elle se dit visible. */
    @GameTest(template = "empty", batch = "zonesSyncOverride")
    public static void anOverrideZoneIsHiddenUnlessItSaysVisible(GameTestHelper helper) {
        SpaceService space = space(helper);
        BlockPos at = spot(helper, 21);
        ServerPlayer player = TestPlayers.connected(helper);
        ClientView client = new ClientView(bytes -> {
        }, space::time);
        Zone quiet = zones(helper).create(fr.eriniumgroup.space.api.environment.EnvironmentOverride.TYPE, inWorld(at),
                ZoneShapes.box(4, 4, 4), pressure(50));
        CompoundTag visible = pressure(50);
        visible.putBoolean("visible", true);
        Zone told = zones(helper).create(fr.eriniumgroup.space.api.environment.EnvironmentOverride.TYPE, inWorld(at),
                ZoneShapes.box(5, 5, 5), visible);
        SpaceServer.get().syncView(player);
        SyncGameTests.received(player).views().forEach(client::receive);
        List<UUID> seen = client.zones().stream().map(ZoneView::id).toList();
        removeAll(helper, quiet, told);
        leave(helper, player);
        helper.assertTrue(seen.contains(told.id()), "the zone that says visible is not sent: " + seen);
        helper.assertTrue(!seen.contains(quiet.id()), "the shape of a quiet override zone is sent");
        helper.succeed();
    }

    /** La commande résume les formes et pagine la liste : un message de taille bornée. */
    @GameTest(template = "empty", batch = "zonesCommandLong")
    public static void theZoneCommandStaysShort(GameTestHelper helper) {
        BlockPos at = spot(helper, 23);
        Ear ear = new Ear(helper, at);
        List<Zone> made = new ArrayList<>();
        List<BlockPos> scattered = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            scattered.add(new BlockPos(2 * (i % 40), 0, i / 40));
        }
        made.add(zones(helper).create(fr.eriniumgroup.space.api.environment.EnvironmentOverride.TYPE, inWorld(at),
                ZoneShapes.cells(scattered), note("x".repeat(5000))));
        for (int i = 0; i < 40; i++) {
            made.add(zones(helper).create(COUNTING, inWorld(at.offset(i, 0, 0)), ZoneShapes.sphere(1), new CompoundTag()));
        }
        String listed = ear.ask(2, "space zone list");
        String next = ear.ask(2, "space zone list 2");
        String info = ear.ask(2, "space zone info " + made.get(0).id());
        removeAll(helper, made.toArray(Zone[]::new));
        helper.assertTrue(listed.length() < 3000 && listed.lines().count() <= 14,
                "the list is " + listed.length() + " characters, " + listed.lines().count() + " lines");
        helper.assertTrue(!next.equals(listed) && next.lines().count() > 1, "no second page: " + next);
        helper.assertTrue(info.length() < 2000 && info.contains("cells") && info.contains("2000"),
                "info is " + info.length() + " characters: " + info.substring(0, Math.min(200, info.length())));
        helper.succeed();
    }
}
