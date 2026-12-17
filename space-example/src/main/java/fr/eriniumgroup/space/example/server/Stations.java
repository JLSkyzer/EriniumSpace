package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.example.ExampleConfig;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.content.ExampleContent;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Les stations : une région ancrée à une orbite, dans une parcelle de la dimension spatiale. Les refus sont des
 * {@link IllegalArgumentException} dont le message peut être montré au joueur.
 */
public final class Stations {
    /** Longueur d'un nom au plus. */
    public static final int MAX_NAME = 32;

    private Stations() {
    }

    /** Le plancher au centre de la parcelle d'une station ou d'un lieu : là qu'on bâtit et qu'on arrive. */
    public static BlockPos dock(Region station) {
        return Game.dock(station);
    }

    public static List<Region> all(MinecraftServer server) {
        return Game.regions(server, Ids.STATION);
    }

    public static Optional<Region> get(MinecraftServer server, UUID id) {
        return Game.space(server).regions().get(id).filter(region -> region.type().equals(Ids.STATION));
    }

    public static boolean owns(Region station, UUID player) {
        return station.owner().filter(Owner.player(player)::equals).isPresent();
    }

    /** Vrai si ce joueur peut s'y rendre : il la possède, y est invité, ou elle est publique. */
    public static boolean mayVisit(MinecraftServer server, Region station, UUID player) {
        return station.data().getBoolean(Areas.OPEN) || Areas.invited(station, player)
                || station.owner().map(owner -> Game.space(server).ownership().may(owner, player,
                        fr.eriniumgroup.space.api.ownership.Actions.BOARD)).orElse(false);
    }

    public static List<Region> visibleTo(MinecraftServer server, UUID player) {
        return all(server).stream().filter(station -> mayVisit(server, station, player)).toList();
    }

    /**
     * Le nom sans ses blancs de bord.
     *
     * @throws IllegalArgumentException s'il est vide, trop long ou porte un caractère invisible ou de mise en forme
     */
    public static String cleanName(String name) {
        String clean = name.strip();
        if (clean.isEmpty() || clean.length() > MAX_NAME
                || clean.chars().anyMatch(c -> c < 32 || c == 127 || c == '§')) {
            throw new IllegalArgumentException("a station name has 1 to " + MAX_NAME + " visible characters");
        }
        return clean;
    }

    /** L'orbite basse de cet astre, celle où le moteur place aussi les véhicules en orbite. */
    static Anchor lowOrbit(Body body, double radii, double phase) {
        return new Anchor(Ref.body(body.id()), Motion.kepler(
                new OrbitElements(body.radius() * radii, 0, 0.35, 0, 0, phase, 600)));
    }

    /** Fonde une station en orbite basse de {@code around} et bâtit son quai. */
    public static Region create(ServerPlayer player, String name, Body around) {
        MinecraftServer server = player.server;
        SpaceService space = Game.space(server);
        List<Region> known = all(server);
        long owned = known.stream().filter(station -> owns(station, player.getUUID())).count();
        if (owned >= ExampleConfig.MAX_STATIONS.get()) {
            throw new IllegalArgumentException("you already own " + owned + " station(s)");
        }
        ServerLevel level = level(server);
        // Un décalage de quelques centaines de mètres par station : voisines, sans se superposer.
        Anchor anchor = lowOrbit(around, 2.5, 0.7 + 0.012 * (1 + known.size() % 500));
        CompoundTag data = new CompoundTag();
        data.put(Areas.MEMBERS, new ListTag());
        data.putBoolean(Areas.OPEN, false);
        Region station = space.regions().request(Ids.STATION).inSpace(Ids.SPACE, 1, 1)
                .owner(Owner.player(player.getUUID())).name(Label.literal(cleanName(name))).anchor(anchor).data(data)
                .create();
        buildDock(level, Game.dock(station));
        return station;
    }

    private static ServerLevel level(MinecraftServer server) {
        ServerLevel level = Game.spaceLevel(server);
        if (level == null) {
            throw new IllegalArgumentException("the space dimension is missing");
        }
        return level;
    }

    /** Un petit pont là où il n'y a rien, et son pas de tir. */
    static void buildDock(ServerLevel level, BlockPos dock) {
        level.getChunkAt(dock);
        int radius = Areas.DOCK_RADIUS;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                BlockPos pos = dock.offset(x, 0, z);
                if (level.getBlockState(pos).isAir()) {
                    boolean edge = Math.abs(x) == radius || Math.abs(z) == radius;
                    level.setBlockAndUpdate(pos, edge ? Blocks.SEA_LANTERN.defaultBlockState()
                            : Blocks.SMOOTH_STONE.defaultBlockState());
                }
            }
        }
        BlockPos pad = dock.offset(2, 1, 0);
        if (level.getBlockState(pad).isAir()) {
            level.setBlockAndUpdate(pad, ExampleContent.LAUNCH_PAD.get().defaultBlockState());
        }
    }

    /** Pose le joueur sur le plancher au centre de cette région. */
    static void arrive(ServerPlayer player, Region region) {
        ServerLevel level = level(player.server);
        BlockPos dock = Game.dock(region);
        Areas.sent(player, region.id());
        Vec3 at = Arrival.near(level, dock.above(), dock, Vec3.atBottomCenterOf(dock.above()));
        player.teleportTo(level, at.x, at.y, at.z, player.getYRot(), player.getXRot());
        player.resetFallDistance();
    }

    /** Emmène le joueur au quai de cette station, réparé au besoin. */
    public static void sendTo(ServerPlayer player, Region station) {
        buildDock(level(player.server), Game.dock(station));
        arrive(player, station);
    }

    public static void invite(MinecraftServer server, Region station, UUID player, boolean invited) {
        CompoundTag data = station.data();
        ListTag members = Areas.members(data);
        members.removeIf(tag -> NbtUtils.loadUUID(tag).equals(player));
        if (invited && !owns(station, player)) {
            members.add(NbtUtils.createUUID(player));
        }
        data.put(Areas.MEMBERS, members);
        Game.space(server).regions().setData(station.id(), data);
    }

    public static void setOpen(MinecraftServer server, Region station, boolean open) {
        CompoundTag data = station.data();
        data.putBoolean(Areas.OPEN, open);
        Game.space(server).regions().setData(station.id(), data);
    }

    public static void rename(MinecraftServer server, Region station, String name) {
        Game.space(server).regions().rename(station.id(), Label.literal(cleanName(name)));
    }

    /** La station disparaît ; sa parcelle est vidée avant de resservir. */
    public static void delete(MinecraftServer server, Region station) {
        Game.space(server).regions().remove(station.id());
    }
}
