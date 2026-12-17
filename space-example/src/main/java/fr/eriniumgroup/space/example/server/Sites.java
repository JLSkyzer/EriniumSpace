package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.orbits.Orbits;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.ExampleConfig;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.AsteroidShape;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.SiteKey;
import fr.eriniumgroup.space.example.content.ExampleContent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Les lieux à découvrir : astéroïdes et épaves. Aucun n'existe en blocs tant que personne n'y va ; la première visite
 * en fait une région, que le joueur garde en y changeant quoi que ce soit.
 */
public final class Sites {
    /** Astéroïdes proposés par champ sur la carte, et lieux déjà visités. */
    private static final int LISTED = 4;
    private static final int VISITED = 12;
    private static final ResourceLocation WRECK_LOOT =
            ResourceLocation.fromNamespaceAndPath(EriniumSpaceExample.ID, "chests/wreck");
    private static final String PLACE = "Place";
    private static final String PAD = "Pad";
    private static final String CREATED = "Created";
    private static final String EXPIRES = "Expires";

    private Sites() {
    }

    private static Optional<SiteKey> key(Region region) {
        return SiteKey.read(region.data().getString(PLACE));
    }

    /** La région du lieu de ce nom, s'il a déjà été visité. */
    static Optional<Region> visited(MinecraftServer server, String name) {
        return Game.regions(server, Ids.SITE).stream()
                .filter(region -> key(region).map(key -> key.name().equals(name)).orElse(false)).findFirst();
    }

    private static List<SpaceEvent> wrecks(SpaceService space) {
        return space.events().active().stream()
                .filter(event -> event.type().equals(Ids.WRECK) && event.anchor().isPresent())
                .map(SpaceEvent.class::cast).toList();
    }

    /** L'orbite écrite dans un mouvement képlérien, ce que sont les épaves. */
    private static Optional<OrbitElements> orbit(Anchor anchor) {
        return Events.orbit(anchor);
    }

    private static Optional<SiteKey> wreck(SpaceEvent event) {
        Anchor anchor = event.anchor().orElseThrow();
        return orbit(anchor).map(
                orbit -> new SiteKey(SiteKey.wreck(event.id()), Id.parse(anchor.around().key()), orbit));
    }

    private static SiteKey asteroid(Body body, AsteroidField field, int index) {
        return new SiteKey(SiteKey.asteroid(body.id(), index), body.id(), field.asteroid(body.id(), index).orbit());
    }

    /**
     * Le lieu de ce nom tel qu'il existe : celui d'une visite passée, l'épave d'un événement en cours, ou l'astéroïde
     * d'un champ.
     */
    static Optional<SiteKey> find(MinecraftServer server, String name) {
        Optional<SiteKey> visited = visited(server, name).flatMap(Sites::key);
        if (visited.isPresent()) {
            return visited;
        }
        SpaceService space = Game.space(server);
        if (SiteKey.isWreck(name)) {
            return wrecks(space).stream().filter(event -> SiteKey.wreck(event.id()).equals(name)).findFirst()
                    .flatMap(Sites::wreck);
        }
        for (Body body : space.universe().bodies()) {
            Optional<AsteroidField> field = AsteroidField.of(body);
            Optional<Integer> index = SiteKey.index(name, body.id());
            if (field.isPresent() && index.isPresent() && index.get() >= 0 && index.get() < field.get().count()) {
                return Optional.of(asteroid(body, field.get(), index.get()));
            }
        }
        return Optional.empty();
    }

    /** Vrai si cette clé de destination désigne un lieu qui existe, orbite comprise. */
    static boolean genuine(MinecraftServer server, String text) {
        return SiteKey.read(text).map(key -> find(server, key.name()).map(key::equals).orElse(false)).orElse(false);
    }

    static Label name(MinecraftServer server, SiteKey key) {
        if (SiteKey.isWreck(key.name())) {
            return Label.translatable("destination." + EriniumSpaceExample.ID + ".wreck");
        }
        return Game.space(server).universe().body(key.around()).flatMap(body -> AsteroidField.of(body)
                        .flatMap(field -> SiteKey.index(key.name(), body.id())
                                .map(index -> Label.literal(field.name() + " #" + index))))
                .orElseGet(() -> Label.translatable("destination." + EriniumSpaceExample.ID + ".lost"));
    }

    /** Ce que la carte propose depuis {@code from} : épaves signalées, lieux déjà visités, astéroïdes proches. */
    static List<Destination> listed(MinecraftServer server, SpacePos from) {
        SpaceService space = Game.space(server);
        List<SiteKey> found = new ArrayList<>();
        wrecks(space).forEach(event -> wreck(event).ifPresent(found::add));
        Game.regions(server, Ids.SITE).stream()
                .sorted(Comparator.comparingDouble((Region r) -> r.data().getDouble(CREATED)).reversed())
                .limit(VISITED).forEach(region -> key(region).ifPresent(found::add));
        double time = space.time();
        for (Body body : space.universe().bodies()) {
            AsteroidField field = AsteroidField.of(body).orElse(null);
            SpacePos centre = space.universe().poseOf(Ref.body(body.id()), time).map(Pose::position).orElse(null);
            if (field == null || centre == null || !centre.system().equals(from.system())) {
                continue;
            }
            record Near(int index, double distance) {
            }
            IntStream.range(0, field.count())
                    .mapToObj(i -> new Near(i,
                            centre.plus(Orbits.positionAt(field.asteroid(body.id(), i).orbit(), time))
                                    .distanceTo(from)))
                    .sorted(Comparator.comparingDouble(Near::distance)).limit(LISTED)
                    .forEach(near -> found.add(asteroid(body, field, near.index())));
        }
        return found.stream().map(key -> new Destination(Ids.PLACE, key.write())).distinct().toList();
    }

    // Visite

    /** La région et le pas de tir d'un lieu. */
    record Opened(Region region, BlockPos pad) {
    }

    /** Le lieu, bâti à sa première visite ; vide s'il n'existe plus. */
    static Optional<Opened> open(MinecraftServer server, String text) {
        ServerLevel level = Game.spaceLevel(server);
        SiteKey wanted = SiteKey.read(text).orElse(null);
        if (level == null || wanted == null) {
            return Optional.empty();
        }
        SpaceService space = Game.space(server);
        Region known = visited(server, wanted.name()).orElse(null);
        if (known != null) {
            BlockPos at = BlockPos.of(known.data().getLong(PAD));
            BlockPos pad = Arrival.restorePad(level, at);
            if (!pad.equals(at)) {
                set(space, known, PAD, pad);
            }
            return Optional.of(new Opened(known, pad));
        }
        SiteKey key = find(server, wanted.name()).orElse(null);
        if (key == null) {
            return Optional.empty();
        }
        double now = space.time();
        CompoundTag data = new CompoundTag();
        data.putString(PLACE, key.write());
        data.putDouble(CREATED, now);
        data.putDouble(EXPIRES, now + ExampleConfig.SITE_LIFETIME_SECONDS.get());
        Region region = space.regions().request(Ids.SITE).inSpace(Ids.SPACE, 1, 1).name(name(server, key))
                .anchor(key.anchor()).data(data).create();
        BlockPos centre = Game.dock(region);
        level.getChunkAt(centre);
        BlockPos pad = SiteKey.isWreck(key.name()) ? buildWreck(level, centre, key.name().hashCode())
                : buildAsteroid(level, centre, space, key);
        set(space, region, PAD, pad);
        return Optional.of(new Opened(region, pad));
    }

    private static void set(SpaceService space, Region region, String name, BlockPos pos) {
        space.regions().get(region.id()).ifPresent(current -> {
            CompoundTag data = current.data();
            data.putLong(name, pos.asLong());
            space.regions().setData(region.id(), data);
        });
    }

    private static BlockState block(Id id) {
        Block block = ForgeRegistries.BLOCKS.getValue(Ids.location(id));
        return block == null || block == Blocks.AIR ? Blocks.STONE.defaultBlockState() : block.defaultBlockState();
    }

    private static BlockPos buildAsteroid(ServerLevel level, BlockPos centre, SpaceService space, SiteKey key) {
        Body body = space.universe().body(key.around()).orElseThrow();
        AsteroidField field = AsteroidField.of(body).orElseThrow();
        AsteroidField.Asteroid asteroid = field.asteroid(body.id(), SiteKey.index(key.name(), body.id()).orElseThrow());
        int top = 0;
        for (AsteroidShape.Block b : AsteroidShape.of(asteroid.seed(), asteroid.size(), field.rock(), field.ores())) {
            level.setBlock(centre.offset(b.x(), b.y(), b.z()), block(b.id()), 2);
            if (b.x() == 0 && b.z() == 0) {
                top = Math.max(top, b.y());
            }
        }
        // Un accostage plat au sommet : un socle de 3 par 3 et le pas de tir au milieu.
        BlockPos floor = centre.above(top);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                level.setBlock(floor.offset(x, 0, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
                for (int y = 1; y <= 3; y++) {
                    level.setBlock(floor.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
        BlockPos pad = floor.above();
        level.setBlock(pad, ExampleContent.LAUNCH_PAD.get().defaultBlockState(), 3);
        return pad;
    }

    private static BlockPos buildWreck(ServerLevel level, BlockPos centre, int seed) {
        Random random = new Random(seed);
        for (int x = -3; x <= 3; x++) {
            for (int z = -6; z <= 6; z++) {
                boolean core = Math.abs(x) <= 1 && Math.abs(z) <= 1;
                if (core || random.nextInt(8) > 0) {
                    level.setBlock(centre.offset(x, -1, z), (random.nextInt(5) == 0 ? Blocks.CRACKED_STONE_BRICKS
                            : Blocks.LIGHT_GRAY_CONCRETE).defaultBlockState(), 2);
                }
                // Des pans de coque encore debout.
                if (Math.abs(x) == 3 && random.nextInt(3) > 0) {
                    int height = 1 + random.nextInt(3);
                    for (int y = 0; y < height; y++) {
                        level.setBlock(centre.offset(x, y, z), (random.nextInt(4) == 0 ? Blocks.IRON_BARS
                                : Blocks.GRAY_CONCRETE).defaultBlockState(), 2);
                    }
                }
            }
        }
        BlockPos chest = centre.offset(0, 0, -5);
        level.setBlock(chest.below(), Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState(), 2);
        level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 2);
        if (level.getBlockEntity(chest) instanceof ChestBlockEntity container) {
            container.setLootTable(WRECK_LOOT, random.nextLong());
        }
        level.setBlock(centre, ExampleContent.LAUNCH_PAD.get().defaultBlockState(), 3);
        return centre;
    }

    /** Un joueur y a changé quelque chose : ce lieu n'expire plus jamais. */
    static void keep(MinecraftServer server, Region region) {
        CompoundTag data = region.data();
        if (data.getDouble(EXPIRES) != Double.POSITIVE_INFINITY) {
            data.putDouble(EXPIRES, Double.POSITIVE_INFINITY);
            Game.space(server).regions().setData(region.id(), data);
        }
    }

    public static boolean permanent(Region region) {
        return region.data().getDouble(EXPIRES) == Double.POSITIVE_INFINITY;
    }

    /** Un lieu que personne n'a modifié finit par disparaître, sauf si quelqu'un y est ou qu'une navette y va. */
    static void forgetExpired(MinecraftServer server) {
        SpaceService space = Game.space(server);
        ServerLevel level = Game.spaceLevel(server);
        double now = space.time();
        for (Region region : Game.regions(server, Ids.SITE)) {
            if (region.data().getDouble(EXPIRES) > now) {
                continue;
            }
            SiteKey key = key(region).orElse(null);
            boolean headed = key != null && space.vessels().all().stream().anyMatch(vessel -> {
                Destination to = vessel.state() instanceof VesselState.Parked parked ? parked.at()
                        : vessel.state() instanceof VesselState.Travelling leg ? leg.to() : null;
                return to != null && to.type().equals(Ids.PLACE) && to.key().equals(key.write());
            });
            boolean occupied = level != null
                    && level.players().stream().anyMatch(player -> region.contains(player.blockPosition()));
            if (!headed && !occupied) {
                space.regions().remove(region.id());
            }
        }
    }
}
