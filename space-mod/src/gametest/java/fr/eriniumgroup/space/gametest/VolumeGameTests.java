package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.AirtightRule;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.environment.Volume;
import fr.eriniumgroup.space.api.environment.VolumeEvent;
import fr.eriniumgroup.space.api.environment.VolumeService;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les volumes étanches et leurs conditions. Chaque essai bâtit sa pièce loin des autres, haut dans le ciel du monde
 * principal, dans un seul chunk qu'il tient chargé, et retire ses zones.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class VolumeGameTests {
    private static final int FAR_X = 800_000;
    private static final int FLOOR = 200;
    private static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final Id OXYGEN = new Id(EriniumSpace.ID, "test_oxygen");
    private static final Id BARS_RULE = new Id(EriniumSpace.ID, "test_airtight_bars");
    private static final Id BROKEN_RULE = new Id(EriniumSpace.ID, "test_airtight_broken");

    /** Les règles d'essai ne jugent rien tant qu'un essai ne les arme pas : elles ne touchent aucun autre. */
    private static boolean barsAirtight;
    private static boolean ruleThrows;
    private static final Id SLOW_REFILL = new Id(EriniumSpace.ID, "test_slow_refill");
    /** La règle de remplissage d'essai refuse l'air. */
    private static boolean refillRefused;

    /** Les événements publiés : « SORTE:zone ». */
    private static final List<String> HEARD = new ArrayList<>();
    private static boolean listening;
    /** Combien de pièces ont été bâties : les copies d'un essai répété ({@code -Prepeat}) n'en partagent aucune. */
    private static int rooms;

    static void declare(RegisterSpaceEvent event) {
        event.refillRule(SLOW_REFILL,
                refill -> refillRefused ? refill.current() : refill.current() + 10 * refill.seconds());
        event.airtightRule(new AirtightRule() {
            @Override
            public Id id() {
                return BARS_RULE;
            }

            @Override
            public boolean applies(ServerLevel level, BlockPos pos, BlockState state) {
                return barsAirtight && state.is(Blocks.IRON_BARS);
            }

            @Override
            public boolean isAirtight(ServerLevel level, BlockPos pos, Direction face) {
                return true;
            }
        });
        event.airtightRule(new AirtightRule() {
            @Override
            public Id id() {
                return BROKEN_RULE;
            }

            @Override
            public int priority() {
                return -10;
            }

            @Override
            public boolean applies(ServerLevel level, BlockPos pos, BlockState state) {
                return ruleThrows && (state.is(Blocks.IRON_BARS) || state.is(Blocks.GLASS));
            }

            @Override
            public boolean isAirtight(ServerLevel level, BlockPos pos, Direction face) {
                throw new IllegalStateException("broken airtight rule");
            }
        });
    }

    /** Une pièce creuse : {@code size} blocs d'air de côté, dans une coque d'une épaisseur. */
    private static final class Room {
        private final GameTestHelper helper;
        private final ServerLevel level;
        /** Le premier bloc d'air. */
        private final BlockPos first;
        private final int size;

        Room(GameTestHelper helper, int number, int size, Block wall) {
            this.helper = helper;
            this.level = helper.getLevel().getServer().overworld();
            this.first = new BlockPos(FAR_X + number * 512 + 3, FLOOR, 3 + 64 * rooms++);
            this.size = size;
            level.getChunk(first.getX() >> 4, first.getZ() >> 4);
            level.setChunkForced(first.getX() >> 4, first.getZ() >> 4, true);
            // La coque et l'intérieur, et une marge d'air : rien d'un essai précédent ne reste.
            for (int x = -2; x <= size + 1; x++) {
                for (int y = -2; y <= size + 1; y++) {
                    for (int z = -2; z <= size + 1; z++) {
                        boolean air = inside(x) && inside(y) && inside(z);
                        boolean shell = x >= -1 && x <= size && y >= -1 && y <= size && z >= -1 && z <= size;
                        set(first.offset(x, y, z), shell && !air ? wall : Blocks.AIR);
                    }
                }
            }
        }

        private boolean inside(int offset) {
            return offset >= 0 && offset < size;
        }

        BlockPos middle() {
            return first.offset(size / 2, size / 2, size / 2);
        }

        /** Un bloc de la paroi ouest, à mi-hauteur. */
        BlockPos wall() {
            return first.offset(-1, size / 2, size / 2);
        }

        void set(BlockPos pos, Block block) {
            level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }

        /** Un joueur casse ce bloc : l'événement de Forge, comme en jeu. */
        void broken(ServerPlayer player, BlockPos pos) {
            player.gameMode.destroyBlock(pos);
        }

        /** Un joueur pose ce bloc : de même. */
        void placed(ServerPlayer player, BlockPos pos, Block block) {
            set(pos, block);
            MinecraftForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(
                    BlockSnapshot.create(level.dimension(), level, pos), level.getBlockState(pos.below()), player));
        }

        Environment environment(BlockPos pos) {
            return space(helper).environment().at(level, pos);
        }

        double pressure() {
            return environment(middle()).pressure();
        }

        /** Les volumes de la pièce sont retirés par l'essai ; le chunk est rendu. */
        void unload() {
            level.setChunkForced(first.getX() >> 4, first.getZ() >> 4, false);
        }
    }

    private static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    private static VolumeService volumes(GameTestHelper helper) {
        return space(helper).volumes();
    }

    private static ServerPlayer builder(GameTestHelper helper) {
        ServerPlayer player = TestPlayers.connected(helper);
        player.setGameMode(GameType.CREATIVE);
        return player;
    }

    private static void left(ServerPlayer player) {
        player.getServer().getPlayerList().remove(player);
    }

    private static Environment air(double gravity) {
        return Environment.builder().gravity(gravity).pressure(101.3).temperature(293).gas(OXYGEN, 0.21).build();
    }

    /**
     * Le vide déclaré autour d'une pièce : sans pression dite dehors, un volume percé cesse aussitôt de dire son air, et
     * « vide » se confondrait avec « non dit ».
     */
    private static Zone emptiness(GameTestHelper helper, Room room) {
        CompoundTag data = EnvironmentOverride.data(Environment.builder().pressure(0).composition(Map.of()).build());
        return space(helper).zones().create(EnvironmentOverride.TYPE, at(room.middle()), ZoneShapes.box(40, 40, 40),
                data);
    }

    private static void listen() {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VolumeEvent.class,
                    e -> HEARD.add(e.kind() + ":" + e.zone().id()));
        }
    }

    private static int heard(VolumeEvent.Kind kind, Zone zone) {
        return (int) HEARD.stream().filter((kind + ":" + zone.id())::equals).count();
    }

    private static boolean listed(GameTestHelper helper, Zone zone) {
        return volumes(helper).volumes().stream().anyMatch(volume -> volume.id().equals(zone.id()));
    }

    /** Les réglages d'essai : environnement relu à chaque tick, recontrôles au rythme voulu. */
    private static void hold(int recheckSeconds, int minRecheckTicks) {
        Settings.reset();
        Settings.hold(SpaceConfig.ENVIRONMENT_SAMPLE_TICKS, 1);
        Settings.hold(SpaceConfig.VOLUME_RECHECK_SECONDS, recheckSeconds);
        Settings.hold(SpaceConfig.VOLUME_MIN_RECHECK_TICKS, minRecheckTicks);
        Settings.hold(SpaceConfig.VOLUME_LEAK_PER_SECOND, 50.0);
    }

    /**
     * Les essais qui ne changent pas de réglage partagent un lot ; chacun des autres a le sien : les essais d'un lot
     * tournent ensemble, et le premier fini remettrait les réglages des autres.
     */
    @GameTest(template = "empty", batch = "volumeBatch")
    public static void aSealedRoomHoldsItsPressure(GameTestHelper helper) {
        listen();
        Room room = new Room(helper, 0, 3, Blocks.STONE);
        Volume found = volumes(helper).detect(room.level, room.middle());
        helper.assertTrue(found.sealed() && found.blocks() == 27 && found.leaks().isEmpty()
                && found.cells().contains(room.first), "detected " + found.sealed() + " " + found.blocks()
                + " " + found.leaks());
        helper.assertTrue(found.bounds().minX == room.first.getX() && found.bounds().maxX == room.first.getX() + 3,
                "bounds " + found.bounds());
        Zone zone = volumes(helper).pressurize(room.level, room.middle(), air(9.81));
        helper.assertTrue(zone.type().equals(EnvironmentOverride.TYPE) && zone.shape().type().equals(ZoneShapes.CELLS)
                && listed(helper, zone), "zone " + zone.type() + " " + zone.shape().type());
        Environment in = room.environment(room.middle());
        helper.assertTrue(in.pressure() == 101.3 && in.temperature() == 293 && in.composition().equals(
                Map.of(OXYGEN, 0.21)), "inside: " + in.pressure() + " " + in.temperature() + " " + in.composition());
        helper.assertTrue(room.environment(room.first).pressure() == 101.3
                && room.environment(room.first.offset(2, 2, 2)).pressure() == 101.3, "a corner is left out");
        helper.assertTrue(room.environment(room.wall()).pressure() == 0
                && room.environment(room.first.above(6)).pressure() == 0, "outside the room");
        helper.assertTrue(space(helper).environment().explain(room.level, room.middle()).stream()
                .map(Contribution::source).anyMatch(new Id(EriniumSpace.ID, "zone")::equals), "no zone layer");
        helper.assertTrue(!volumes(helper).leaking(zone), "leaking");
        // L'événement suit l'enregistrement : il est déjà là.
        helper.assertTrue(heard(VolumeEvent.Kind.SEALED, zone) == 1, "heard " + HEARD);
        // Un volume suit ses blocs : il n'est ni déplacé ni reformé, et de nouvelles données le laissent volume.
        for (Runnable change : List.<Runnable>of(
                () -> space(helper).zones().move(zone.id(), at(room.middle().above(20))),
                () -> space(helper).zones().setShape(zone.id(), ZoneShapes.sphere(3)))) {
            boolean refused = false;
            try {
                change.run();
            } catch (SpaceRefusedException e) {
                refused = true;
            }
            helper.assertTrue(refused, "the volume was changed as a plain zone");
        }
        CompoundTag only = new CompoundTag();
        only.putDouble("gravity", 2);
        space(helper).zones().setData(zone.id(), only);
        helper.assertTrue(listed(helper, zone) && room.environment(room.middle()).gravity() == 2
                && room.pressure() == 0, "new data: " + listed(helper, zone) + " " + room.pressure());
        volumes(helper).release(zone);
        helper.assertTrue(!listed(helper, zone) && space(helper).zones().get(zone.id()).isEmpty()
                && room.pressure() == 0, "released");
        room.unload();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "volumeBatch")
    public static void aBatchAbandonedReleasesTheVolume(GameTestHelper helper) {
        listen();
        Room room = new Room(helper, 1, 3, Blocks.STONE);
        Zone[] made = new Zone[1];
        try {
            space(helper).storage().batch(Durability.IMMEDIATE, batch -> {
                made[0] = volumes(helper).pressurize(room.level, room.middle(), air(9.81));
                helper.assertTrue(room.pressure() == 101.3, "not pressurized in the batch: " + room.pressure());
                throw new IllegalStateException("not paid");
            });
        } catch (IllegalStateException expected) {
            helper.assertTrue("not paid".equals(expected.getMessage()), expected.toString());
        }
        helper.assertTrue(made[0] != null, "nothing was made");
        helper.assertTrue(!listed(helper, made[0]) && space(helper).zones().get(made[0].id()).isEmpty()
                && room.pressure() == 0, "still there: " + room.pressure());
        helper.assertTrue(heard(VolumeEvent.Kind.SEALED, made[0]) == 0, "announced " + HEARD);
        SpaceServer.get().restartZones();
        helper.assertTrue(!listed(helper, made[0]) && SpaceServer.get().zoneProblems().isEmpty(), "saved");
        room.unload();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "volumeBatch")
    public static void aClientCannotPressurize(GameTestHelper helper) {
        Room room = new Room(helper, 2, 3, Blocks.STONE);
        String create = "space zone create " + EnvironmentOverride.TYPE + " sphere 4";
        ZoneGameTests.Ear ear = new ZoneGameTests.Ear(helper, room.middle());
        for (int permission : new int[] {0, 2}) {
            ear.ask(permission, create);
            helper.assertTrue(space(helper).zones().at(room.level, room.middle()).isEmpty(),
                    "created by a source of level " + permission);
        }
        VolumeService volumes = volumes(helper);
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread other = new Thread(() -> {
            try {
                volumes.pressurize(room.level, room.middle(), air(9.81));
            } catch (Throwable e) {
                thrown.set(e);
            }
        });
        other.start();
        try {
            other.join(5_000);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        helper.assertTrue(thrown.get() instanceof IllegalStateException
                && thrown.get().getMessage().contains("server thread"), "off the server thread: " + thrown.get());
        helper.assertTrue(space(helper).zones().at(room.level, room.middle()).isEmpty(), "a volume was made");
        room.unload();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "volumeBatch")
    public static void aVolumeWithItsOwnGravityOverridesTheBody(GameTestHelper helper) {
        Room room = new Room(helper, 3, 5, Blocks.STONE);
        double outside = room.environment(room.first.above(9)).gravity();
        // Au-dessus de la mer, la gravité de Terra décroît avec l'altitude.
        helper.assertTrue(outside > 9 && outside < 9.81, "outside " + outside);
        Zone zone = volumes(helper).pressurize(room.level, room.middle(), air(1.62));
        helper.assertTrue(room.environment(room.middle()).gravity() == 1.62
                && room.environment(room.first.above(9)).gravity() == outside, "gravity of the volume");
        // La plus petite zone qui recouvre a le dernier mot, sur ce qu'elle dit seulement.
        CompoundTag weightless = new CompoundTag();
        weightless.putDouble("gravity", 0);
        Zone inner = space(helper).zones().create(EnvironmentOverride.TYPE, at(room.middle()), ZoneShapes.sphere(0.6),
                weightless);
        Environment in = room.environment(room.middle());
        helper.assertTrue(in.gravity() == 0 && in.pressure() == 101.3, "inner: " + in.gravity() + " " + in.pressure());
        helper.assertTrue(room.environment(room.first).gravity() == 1.62, "beyond the inner zone");
        // Une valeur impossible n'est pas dite.
        CompoundTag impossible = new CompoundTag();
        impossible.putDouble("gravity", Double.NaN);
        impossible.putDouble("pressure", -5);
        space(helper).zones().setData(inner.id(), impossible);
        in = room.environment(room.middle());
        helper.assertTrue(in.gravity() == 1.62 && in.pressure() == 101.3,
                "impossible: " + in.gravity() + " " + in.pressure());
        space(helper).zones().remove(inner.id());
        Zone changed = volumes(helper).setEnvironment(zone, air(3));
        helper.assertTrue(room.environment(room.middle()).gravity() == 3 && listed(helper, changed)
                && !volumes(helper).leaking(changed), "changed");
        volumes(helper).release(changed);
        room.unload();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "volumeBatch")
    public static void detectingLoadsNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        BlockPos far = new BlockPos(FAR_X + 90_000, FLOOR, 0);
        Volume found = volumes(helper).detect(level, far);
        helper.assertTrue(!found.sealed() && found.leaks().equals(List.of(far)) && found.blocks() == 0,
                "detected " + found.sealed() + " " + found.blocks() + " " + found.leaks());
        helper.assertTrue(!level.hasChunk(far.getX() >> 4, far.getZ() >> 4), "a chunk was loaded");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "volumeBatch")
    public static void aFullBlockIsNotAnInside(GameTestHelper helper) {
        Room room = new Room(helper, 4, 3, Blocks.STONE);
        for (Runnable asked : List.<Runnable>of(() -> volumes(helper).detect(room.level, room.wall()),
                () -> volumes(helper).pressurize(room.level, room.wall(), air(9.81)))) {
            boolean refused = false;
            try {
                asked.run();
            } catch (IllegalArgumentException e) {
                refused = true;
            }
            helper.assertTrue(refused, "accepted");
        }
        room.unload();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "volumeBreak", timeoutTicks = 200)
    public static void breakingAWallStartsALeakAndPressureFalls(GameTestHelper helper) {
        listen();
        Room room = new Room(helper, 5, 3, Blocks.STONE);
        ServerPlayer player = builder(helper);
        // Seul l'événement peut le faire voir avant la fin de l'essai.
        hold(3600, 2);
        Zone[] zone = new Zone[1];
        Zone outside = emptiness(helper, room);
        double[] seen = new double[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zone[0] = volumes(helper).pressurize(room.level, room.middle(), air(1.62));
                    room.broken(player, room.wall());
                    helper.assertTrue(room.level.getBlockState(room.wall()).isAir(), "not broken");
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(volumes(helper).leaking(zone[0]), "not leaking");
                    helper.assertTrue(heard(VolumeEvent.Kind.LEAKING, zone[0]) == 1, "heard " + HEARD);
                    seen[0] = room.pressure();
                    helper.assertTrue(seen[0] > 60 && seen[0] < 101.3, "just after: " + seen[0]);
                    Environment in = room.environment(room.middle());
                    helper.assertTrue(in.composition().equals(Map.of(OXYGEN, 0.21)) && in.temperature() == 293
                            && in.gravity() == 1.62, "while falling: " + in.composition() + " " + in.temperature());
                })
                .thenIdle(10)
                .thenExecute(() -> helper.assertTrue(room.pressure() < seen[0] && room.pressure() > 0,
                        "falling: " + room.pressure() + " after " + seen[0]))
                .thenIdle(40)
                .thenExecute(() -> {
                    Environment in = room.environment(room.middle());
                    helper.assertTrue(in.says(Contribution.PRESSURE) && in.pressure() == 0 && in.composition().isEmpty()
                            && in.temperature() != 293,
                            "empty: " + in.pressure() + " " + in.composition() + " " + in.temperature());
                    // La gravité artificielle n'est pas de l'air : elle reste.
                    helper.assertTrue(in.gravity() == 1.62, "gravity " + in.gravity());
                    helper.assertTrue(heard(VolumeEvent.Kind.LEAKING, zone[0]) == 1, "heard again " + HEARD);
                    space(helper).zones().remove(outside.id());
                    volumes(helper).release(zone[0]);
                    left(player);
                    room.unload();
                    Settings.reset();
                })
                .thenSucceed();
    }

    /** Un piston rebouche une paroi puis en perce une, une explosion en détruit une : vus sans que rien ne le dise. */
    @GameTest(template = "empty", batch = "volumeMoves", timeoutTicks = 200)
    public static void pistonsAndExplosionsAreSeen(GameTestHelper helper) {
        Room plugged = new Room(helper, 30, 3, Blocks.STONE);
        Room pierced = new Room(helper, 31, 3, Blocks.STONE);
        Room blown = new Room(helper, 32, 3, Blocks.GLASS);
        // Seuls les événements peuvent les faire voir avant la fin de l'essai.
        hold(3600, 2);
        Zone[] zones = new Zone[3];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zones[0] = volumes(helper).pressurize(plugged.level, plugged.middle(), air(9.81));
                    zones[1] = volumes(helper).pressurize(pierced.level, pierced.middle(), air(9.81));
                    zones[2] = volumes(helper).pressurize(blown.level, blown.middle(), air(9.81));
                    // Percée sans événement, et dite au moteur : elle fuit.
                    plugged.set(plugged.wall(), Blocks.AIR);
                    volumes(helper).recheck(zones[0]);
                    helper.assertTrue(volumes(helper).leaking(zones[0]), "the hole is not seen");
                })
                .thenIdle(4)
                .thenExecute(() -> {
                    // Un piston pousse une pierre dans le trou.
                    piston(plugged, plugged.wall().west(2), Direction.EAST);
                    plugged.set(plugged.wall().west(), Blocks.STONE);
                    power(plugged, plugged.wall().west(3));
                    // Un autre, dans l'épaisseur de la paroi, la fait glisser : sa tête prend la place d'un bloc plein, et
                    // l'air passe par ses côtés.
                    piston(pierced, pierced.wall().south(), Direction.NORTH);
                    power(pierced, pierced.wall().south().west());
                    BlockPos out = blown.wall().west();
                    blown.level.explode(null, out.getX() + 0.5, out.getY() + 0.5, out.getZ() + 0.5, 2.0f,
                            net.minecraft.world.level.Level.ExplosionInteraction.BLOCK);
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    boolean restored = !volumes(helper).leaking(zones[0]);
                    boolean leaking = volumes(helper).leaking(zones[1]);
                    boolean exploded = volumes(helper).leaking(zones[2]);
                    for (Zone zone : zones) {
                        volumes(helper).release(zone);
                    }
                    for (int west = 1; west <= 3; west++) {
                        plugged.set(plugged.wall().west(west), Blocks.AIR);
                    }
                    pierced.set(pierced.wall().south().west(), Blocks.AIR);
                    pierced.set(pierced.wall().south(), Blocks.STONE);
                    plugged.unload();
                    pierced.unload();
                    blown.unload();
                    Settings.reset();
                    helper.assertTrue(restored && leaking && exploded, "plugged by a piston " + restored
                            + ", pierced by a piston " + leaking + ", blown up " + exploded);
                })
                .thenSucceed();
    }

    /** Un piston à cette place, tourné de ce côté. */
    private static void piston(Room room, BlockPos at, Direction facing) {
        room.level.setBlock(at, Blocks.PISTON.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING, facing),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    /** Un bloc de redstone, posé avec les mises à jour : le piston voisin part. */
    private static void power(Room room, BlockPos at) {
        room.level.setBlockAndUpdate(at, Blocks.REDSTONE_BLOCK.defaultBlockState());
    }

    @GameTest(template = "empty", batch = "volumeRepair", timeoutTicks = 200)
    public static void repairingTheWallRestoresThePressure(GameTestHelper helper) {
        listen();
        Room room = new Room(helper, 6, 3, Blocks.STONE);
        ServerPlayer player = builder(helper);
        hold(3600, 2);
        Zone[] zone = new Zone[1];
        Zone outside = emptiness(helper, room);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zone[0] = volumes(helper).pressurize(room.level, room.middle(), air(9.81));
                    room.broken(player, room.wall());
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    helper.assertTrue(volumes(helper).leaking(zone[0]) && room.pressure() < 101.3 && room.pressure() > 0,
                            "no leak: " + room.pressure());
                    room.placed(player, room.wall(), Blocks.STONE);
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(!volumes(helper).leaking(zone[0]), "still leaking");
                    helper.assertTrue(room.pressure() == 101.3, "pressure " + room.pressure());
                    helper.assertTrue(heard(VolumeEvent.Kind.RESTORED, zone[0]) == 1, "heard " + HEARD);
                    space(helper).zones().remove(outside.id());
                    volumes(helper).release(zone[0]);
                    left(player);
                    room.unload();
                    Settings.reset();
                })
                .thenSucceed();
    }

    /**
     * Rebouché, un volume retrouve son air comme la règle d'un mod le décide : refusé, puis au débit voulu ; percé de
     * nouveau en chemin, il fuit depuis ce qu'il avait.
     */
    @GameTest(template = "empty", batch = "volumeRefill", timeoutTicks = 500)
    public static void aModDecidesHowARepairedVolumeRefills(GameTestHelper helper) {
        listen();
        Room room = new Room(helper, 40, 3, Blocks.STONE);
        ServerPlayer player = builder(helper);
        hold(3600, 2);
        Settings.hold(SpaceConfig.REFILL_RULE, SLOW_REFILL.toString());
        Zone[] zone = new Zone[1];
        double[] seen = new double[2];
        Zone outside = emptiness(helper, room);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zone[0] = volumes(helper).pressurize(room.level, room.middle(), air(9.81));
                    room.broken(player, room.wall());
                })
                .thenIdle(16)
                .thenExecute(() -> {
                    refillRefused = true;
                    room.placed(player, room.wall(), Blocks.STONE);
                })
                .thenIdle(6)
                .thenExecute(() -> {
                    seen[0] = room.pressure();
                    helper.assertTrue(!volumes(helper).leaking(zone[0]) && seen[0] < 90 && seen[0] > 0,
                            "the air came back at once: " + seen[0]);
                })
                .thenIdle(45)
                .thenExecute(() -> {
                    helper.assertTrue(room.pressure() == seen[0], "refused air arrived: " + room.pressure());
                    refillRefused = false;
                })
                .thenIdle(21)
                .thenExecute(() -> {
                    seen[1] = room.pressure();
                    helper.assertTrue(seen[1] > seen[0] && seen[1] <= seen[0] + 20.001 && seen[1] < 101.3,
                            "one or two steps of 10 kPa from " + seen[0] + ": " + seen[1]);
                    room.broken(player, room.wall());
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(volumes(helper).leaking(zone[0]) && room.pressure() < seen[1],
                            "the new leak starts from the full pressure: " + room.pressure() + " after " + seen[1]);
                    room.placed(player, room.wall(), Blocks.STONE);
                })
                .thenWaitUntil(() -> helper.assertTrue(room.pressure() == 101.3, "never full: " + room.pressure()))
                .thenExecute(() -> {
                    space(helper).zones().remove(outside.id());
                    volumes(helper).release(zone[0]);
                    left(player);
                    room.unload();
                    refillRefused = false;
                    Settings.reset();
                })
                .thenSucceed();
    }

    /** Un volume agrandi reste étanche et prend sa nouvelle forme ; réduit, de même. */
    @GameTest(template = "empty", batch = "volumeShape", timeoutTicks = 200)
    public static void aVolumeThatChangesShapeStaysSealed(GameTestHelper helper) {
        Room room = new Room(helper, 7, 5, Blocks.STONE);
        ServerPlayer player = builder(helper);
        // Une cloison au milieu, dans le plan x = 2.
        for (int y = 0; y < 5; y++) {
            for (int z = 0; z < 5; z++) {
                room.set(room.first.offset(2, y, z), Blocks.STONE);
            }
        }
        BlockPos beyond = room.first.offset(3, 1, 1);
        BlockPos door = room.first.offset(2, 2, 2);
        hold(3600, 2);
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zone[0] = volumes(helper).pressurize(room.level, room.first, air(9.81));
                    helper.assertTrue(room.environment(beyond).pressure() == 0, "beyond the partition");
                    room.broken(player, door);
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(!volumes(helper).leaking(zone[0]), "leaking");
                    helper.assertTrue(room.environment(beyond).pressure() == 101.3
                            && room.environment(door).pressure() == 101.3, "not grown");
                    room.placed(player, door, Blocks.STONE);
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(!volumes(helper).leaking(zone[0]), "leaking");
                    helper.assertTrue(room.environment(beyond).pressure() == 0
                            && room.environment(room.first).pressure() == 101.3, "not shrunk");
                    volumes(helper).release(zone[0]);
                    left(player);
                    room.unload();
                    Settings.reset();
                })
                .thenSucceed();
    }

    /**
     * Sans la veille des pistons et des explosions (le réglage à {@code false}), un trou qu'ils font n'est vu qu'au
     * recontrôle suivant, comme celui d'un fluide.
     */
    @GameTest(template = "empty", batch = "volumeExplosion", timeoutTicks = 200)
    public static void aPistonOrExplosionHoleIsFoundAtTheNextRecheck(GameTestHelper helper) {
        Room room = new Room(helper, 8, 3, Blocks.GLASS);
        hold(3, 1);
        Settings.hold(SpaceConfig.VOLUME_WATCH_MOVES, false);
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zone[0] = volumes(helper).pressurize(room.level, room.middle(), air(9.81));
                    BlockPos out = room.wall().west();
                    room.level.explode(null, out.getX() + 0.5, out.getY() + 0.5, out.getZ() + 0.5, 3.0F,
                            Level.ExplosionInteraction.BLOCK);
                    helper.assertTrue(room.level.getBlockState(room.wall()).isAir(), "the wall held");
                })
                .thenIdle(20)
                .thenExecute(() -> helper.assertTrue(!volumes(helper).leaking(zone[0]) && room.pressure() == 101.3,
                        "seen before the recheck: " + room.pressure()))
                .thenIdle(50)
                .thenExecute(() -> {
                    helper.assertTrue(volumes(helper).leaking(zone[0]) && room.pressure() < 101.3,
                            "not seen at the recheck: " + room.pressure());
                    volumes(helper).release(zone[0]);
                    room.unload();
                    Settings.reset();
                })
                .thenSucceed();
    }

    /** Un mod qui change un bloc sans que le moteur le voie fait revoir le volume, tout de suite ou au plus tôt. */
    @GameTest(template = "empty", batch = "volumeAsked", timeoutTicks = 200)
    public static void aVolumeIsCheckedAgainWhenAsked(GameTestHelper helper) {
        Room room = new Room(helper, 9, 3, Blocks.GLASS);
        hold(3_600, 1);
        listen();
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zone[0] = volumes(helper).pressurize(room.level, room.middle(), air(9.81));
                    room.set(room.wall(), Blocks.AIR);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(!volumes(helper).leaking(zone[0]), "seen without being asked");
                    helper.assertTrue(!volumes(helper).recheck(zone[0]).orElseThrow().sealed(), "found sealed");
                    helper.assertTrue(volumes(helper).leaking(zone[0]), "not applied at once");
                    helper.assertTrue(heard(VolumeEvent.Kind.LEAKING, zone[0]) == 1, "not announced");
                    room.set(room.wall(), Blocks.GLASS);
                    helper.assertTrue(volumes(helper).recheck(room.level, room.wall()) == 1, "no volume near");
                    helper.assertTrue(volumes(helper).recheck(room.level, room.wall().west(40)) == 0, "a far block");
                    helper.assertTrue(volumes(helper).leaking(zone[0]), "a mark is not a check");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(!volumes(helper).leaking(zone[0]), "the marked volume was not checked");
                    helper.assertTrue(volumes(helper).recheck(zone[0]).orElseThrow().sealed(), "not sealed");
                    volumes(helper).release(zone[0]);
                    room.unload();
                    Settings.reset();
                })
                .thenSucceed();
    }

    /** Une porte fermée retient l'air, ouverte non ; la manœuvrer sans cesse ne fait pas plus de balayages. */
    @GameTest(template = "empty", batch = "volumeDoor", timeoutTicks = 400)
    public static void aDoorOpeningEveryTickDoesNotFlood(GameTestHelper helper) {
        Room room = new Room(helper, 9, 3, Blocks.STONE);
        ServerPlayer player = builder(helper);
        BlockPos low = room.first.west();
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST);
        room.level.setBlock(low, door, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        room.level.setBlock(low.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        hold(5, 10);
        Zone[] zone = new Zone[1];
        long[] scans = new long[1];
        int[] tick = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zone[0] = volumes(helper).pressurize(room.level, room.middle(), air(9.81));
                    helper.assertTrue(room.environment(low).pressure() == 101.3, "the doorway");
                    scans[0] = SpaceServer.get().volumeScans(zone[0].id());
                })
                // Une période et demie : un seul recontrôle, quoi que fasse la porte.
                .thenExecuteFor(150, () -> {
                    BlockState now = room.level.getBlockState(low);
                    ((DoorBlock) Blocks.OAK_DOOR).setOpen(null, room.level, now, low, tick[0]++ % 2 == 0);
                })
                .thenExecute(() -> {
                    long done = SpaceServer.get().volumeScans(zone[0].id()) - scans[0];
                    helper.assertTrue(done == 1, "scans while the door moved: " + done);
                    ((DoorBlock) Blocks.OAK_DOOR).setOpen(null, room.level, room.level.getBlockState(low), low, false);
                    scans[0] = SpaceServer.get().volumeScans(zone[0].id());
                })
                // Poser un bloc dans la pièce à chaque tick ne fait qu'un balayage par intervalle.
                .thenExecuteFor(40, () -> room.placed(player, room.first, Blocks.TORCH))
                .thenIdle(12)
                .thenExecute(() -> {
                    long done = SpaceServer.get().volumeScans(zone[0].id()) - scans[0];
                    helper.assertTrue(done >= 3 && done <= 6, "scans while blocks were placed: " + done);
                    helper.assertTrue(!volumes(helper).leaking(zone[0]) && room.pressure() == 101.3,
                            "closed: " + room.pressure());
                    ((DoorBlock) Blocks.OAK_DOOR).setOpen(null, room.level, room.level.getBlockState(low), low, true);
                    room.placed(player, room.first, Blocks.TORCH);
                })
                .thenIdle(14)
                .thenExecute(() -> {
                    helper.assertTrue(volumes(helper).leaking(zone[0]), "open and not leaking");
                    volumes(helper).release(zone[0]);
                    left(player);
                    room.unload();
                    Settings.reset();
                })
                .thenSucceed();
    }

    /** Le budget d'un tick : un volume à la fois quand il ne laisse place à rien d'autre. */
    @GameTest(template = "empty", batch = "volumeBudget", timeoutTicks = 200)
    public static void theRechecksOfATickStayWithinTheBudget(GameTestHelper helper) {
        Room one = new Room(helper, 10, 3, Blocks.STONE);
        Room two = new Room(helper, 11, 3, Blocks.STONE);
        ServerPlayer player = builder(helper);
        hold(3600, 1);
        Settings.hold(SpaceConfig.VOLUME_BLOCKS_PER_TICK, 1);
        List<Zone> zones = new ArrayList<>();
        long[] last = new long[1];
        long[] most = new long[1];
        long[] total = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zones.add(volumes(helper).pressurize(one.level, one.middle(), air(9.81)));
                    zones.add(volumes(helper).pressurize(two.level, two.middle(), air(9.81)));
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    last[0] = scans(zones);
                    one.broken(player, one.wall());
                    two.broken(player, two.wall());
                })
                .thenExecuteFor(8, () -> {
                    long now = scans(zones);
                    most[0] = Math.max(most[0], now - last[0]);
                    total[0] += now - last[0];
                    last[0] = now;
                })
                .thenExecute(() -> {
                    helper.assertTrue(most[0] == 1 && total[0] == 2, "most " + most[0] + ", in all " + total[0]);
                    zones.forEach(volumes(helper)::release);
                    left(player);
                    one.unload();
                    two.unload();
                    Settings.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "volumeRules")
    public static void anAirtightRuleFromAModIsUsed(GameTestHelper helper) {
        Room room = new Room(helper, 12, 3, Blocks.STONE);
        room.set(room.wall(), Blocks.IRON_BARS);
        helper.assertTrue(!volumes(helper).detect(room.level, room.middle()).sealed(), "bars are airtight by default");
        barsAirtight = true;
        try {
            Volume found = volumes(helper).detect(room.level, room.middle());
            helper.assertTrue(found.sealed() && found.blocks() == 27, "with the rule: " + found.sealed() + " "
                    + found.blocks());
        } finally {
            barsAirtight = false;
        }
        room.unload();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "volumeRules")
    public static void aRuleThatThrowsFallsBackToTheDefault(GameTestHelper helper) {
        Room glass = new Room(helper, 13, 3, Blocks.STONE);
        glass.set(glass.wall(), Blocks.GLASS);
        Room bars = new Room(helper, 14, 3, Blocks.STONE);
        bars.set(bars.wall(), Blocks.IRON_BARS);
        ruleThrows = true;
        barsAirtight = true;
        try {
            helper.assertTrue(volumes(helper).detect(glass.level, glass.middle()).sealed(), "glass, by default sealed");
            // La première règle qui juge ces barreaux lève : c'est celle du moteur qui répond, pas la règle suivante.
            helper.assertTrue(!volumes(helper).detect(bars.level, bars.middle()).sealed(), "bars, by default open");
        } finally {
            ruleThrows = false;
            barsAirtight = false;
        }
        glass.unload();
        bars.unload();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "volumeGiant", timeoutTicks = 100)
    public static void anOpenGiantVolumeStopsTheScan(GameTestHelper helper) {
        Room room = new Room(helper, 15, 7, Blocks.STONE);
        hold(3600, 2);
        Settings.hold(SpaceConfig.VOLUME_MAX_BLOCKS, 100);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    Volume big = volumes(helper).detect(room.level, room.middle());
                    helper.assertTrue(!big.sealed() && big.blocks() == 100 && big.leaks().size() == 1,
                            "too big: " + big.sealed() + " " + big.blocks() + " " + big.leaks());
                    Volume open = volumes(helper).detect(room.level, room.first.above(12));
                    helper.assertTrue(!open.sealed() && open.blocks() == 0, "open: " + open.blocks());
                    String refused = null;
                    try {
                        volumes(helper).pressurize(room.level, room.middle(), air(9.81));
                    } catch (IllegalStateException e) {
                        refused = e.getMessage();
                    }
                    helper.assertTrue(refused != null, "pressurized");
                    helper.assertTrue(space(helper).zones().at(room.level, room.middle()).isEmpty(), "a zone was made");
                    room.unload();
                    Settings.reset();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "volumeRestart", timeoutTicks = 200)
    public static void volumesSurviveARestart(GameTestHelper helper) {
        Room room = new Room(helper, 16, 3, Blocks.STONE);
        ServerPlayer player = builder(helper);
        hold(3600, 2);
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zone[0] = volumes(helper).pressurize(room.level, room.middle(), air(9.81));
                    SpaceServer.get().restartZones();
                    helper.assertTrue(listed(helper, zone[0]) && room.pressure() == 101.3, "lost: " + room.pressure());
                    room.broken(player, room.wall());
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(volumes(helper).leaking(zone[0]), "not checked after the restart");
                    SpaceServer.get().restartZones();
                    helper.assertTrue(volumes(helper).leaking(zone[0]) && room.pressure() < 101.3,
                            "the leak is forgotten: " + room.pressure());
                    volumes(helper).release(zone[0]);
                    left(player);
                    room.unload();
                    Settings.reset();
                })
                .thenSucceed();
    }

    /** Les balayages de ces volumes, ensemble. */
    private static long scans(List<Zone> volumes) {
        return volumes.stream().mapToLong(zone -> SpaceServer.get().volumeScans(zone.id())).sum();
    }

    private static Anchor at(BlockPos pos) {
        return new Anchor(Ref.level(OVERWORLD), Motion.fixed(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
    }

    // Relecture du lot 4 : points 1, 4 et 5

    /** Une surcharge n'écrit que les grandeurs que ses conditions disent : le reste du lieu est laissé. */
    @GameTest(template = "empty", batch = "volumeBatch")
    public static void anOverrideSaysOnlyWhatItsConditionsSay(GameTestHelper helper) {
        helper.assertTrue(EnvironmentOverride.data(Environment.builder().pressure(50).build()).getAllKeys()
                .equals(java.util.Set.of("pressure")), "one quantity said, written: "
                + EnvironmentOverride.data(Environment.builder().pressure(50).build()));
        // Le vide et l'apesanteur, dits, s'écrivent.
        CompoundTag emptiness = EnvironmentOverride.data(Environment.builder().pressure(0).gravity(0).build());
        helper.assertTrue(emptiness.getAllKeys().equals(java.util.Set.of("pressure", "gravity")),
                "a said vacuum: " + emptiness);
        // Ce que la javadoc de pressurize propose, là où personne n'a rien dit : ni apesanteur, ni zéro kelvin.
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        Environment breathable = space(helper).environment().at(nether, BlockPos.ZERO).toBuilder().pressure(101.3)
                .gas(OXYGEN, 0.21).build();
        CompoundTag written = EnvironmentOverride.data(breathable);
        helper.assertTrue(written.getAllKeys().equals(java.util.Set.of("pressure", "composition")),
                "nothing was said of gravity or temperature here: " + written);
        helper.succeed();
    }

    /** Une copie périmée des données, ou une clé « volume » d'un mod, ne change pas l'état d'un volume. */
    @GameTest(template = "empty", batch = "volumeStale", timeoutTicks = 200)
    public static void aStaleCopyOfAVolumesDataDoesNotResetIt(GameTestHelper helper) {
        Room room = new Room(helper, 20, 3, Blocks.STONE);
        ServerPlayer player = builder(helper);
        hold(3600, 2);
        Zone[] zone = new Zone[1];
        CompoundTag[] stale = new CompoundTag[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    zone[0] = volumes(helper).pressurize(room.level, room.middle(), air(9.81));
                    stale[0] = zone[0].data();
                    room.broken(player, room.wall());
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(volumes(helper).leaking(zone[0]), "not leaking");
                    Zone after = space(helper).zones().setData(zone[0].id(), stale[0]);
                    boolean stillLeaking = volumes(helper).leaking(after);
                    CompoundTag odd = new CompoundTag();
                    odd.putDouble("volume", 1);
                    odd.putDouble("pressure", 50);
                    CompoundTag state = space(helper).zones().setData(zone[0].id(), odd).data().getCompound("volume");
                    // Retirée comme une zone : sans son état, ce ne serait plus un volume à libérer.
                    space(helper).zones().remove(zone[0].id());
                    left(player);
                    room.unload();
                    Settings.reset();
                    helper.assertTrue(stillLeaking, "a stale copy stopped the leak");
                    helper.assertTrue(state.getInt("x") == room.middle().getX() && state.getInt("y") == room.middle().getY()
                            && state.getInt("z") == room.middle().getZ() && state.getBoolean("leaking"),
                            "a mod's \"volume\" key replaced the state: " + state);
                })
                .thenSucceed();
    }

    /** Percé là où personne ne dit la pression, un volume cesse de dire son air : il ne passe pas par le vide. */
    @GameTest(template = "empty", batch = "volumeUnsaid", timeoutTicks = 200)
    public static void aLeakWhereNoPressureIsSaidIsNotAVacuum(GameTestHelper helper) {
        Room room = new Room(helper, 21, 3, Blocks.STONE);
        ServerPlayer player = builder(helper);
        hold(3600, 2);
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertTrue(space(helper).environment().explain(room.level, room.middle()).stream()
                            .noneMatch(said -> said.changed().contains(Contribution.PRESSURE)),
                            "a pressure is already said here: the test tells nothing");
                    zone[0] = volumes(helper).pressurize(room.level, room.middle(), air(1.62));
                    room.broken(player, room.wall());
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(volumes(helper).leaking(zone[0]), "not leaking");
                    var said = space(helper).environment().explain(room.level, room.middle());
                    boolean air = said.stream().anyMatch(layer -> layer.changed().contains(Contribution.PRESSURE)
                            || layer.changed().contains(Contribution.COMPOSITION)
                            || layer.changed().contains(Contribution.TEMPERATURE));
                    double gravity = room.environment(room.middle()).gravity();
                    volumes(helper).release(zone[0]);
                    left(player);
                    room.unload();
                    Settings.reset();
                    helper.assertTrue(!air, "the leaking volume still says its air: " + said);
                    helper.assertTrue(gravity == 1.62, "its gravity is not air, it stays: " + gravity);
                })
                .thenSucceed();
    }
}
