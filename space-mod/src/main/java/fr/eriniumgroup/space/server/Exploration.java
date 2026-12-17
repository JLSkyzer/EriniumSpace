package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.asteroids.AsteroidField;
import fr.eriniumgroup.space.core.asteroids.AsteroidShape;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.core.events.SpaceEventImpl;
import fr.eriniumgroup.space.core.legacy.bodies.LegacyBodies;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.core.sites.Site;
import fr.eriniumgroup.space.core.sites.SiteKeys;
import fr.eriniumgroup.space.core.stations.Parcels;
import fr.eriniumgroup.space.core.legacy.vessels.Destination;
import fr.eriniumgroup.space.core.zones.Zone;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Ce que le prototype donne à découvrir : astéroïdes et épaves qui deviennent des lieux quand on y va, ce qu'il
 * montre et annonce de ses événements, zones qui avertissent.
 */
public final class Exploration {
    /** Astéroïdes proposés par champ sur la carte. */
    private static final int LISTED = 4;
    /** Au-delà, un astéroïde n'est pas dessiné : il serait invisible. */
    private static final double SIGHT = 250_000;
    private static final int DRAWN = 24;
    private static final ResourceLocation WRECK_LOOT =
            ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "chests/wreck");

    private final MinecraftServer server;
    private final SpaceSimulation simulation;
    private final Sites sites;
    private final EventServiceImpl events;
    /** Les zones où chaque joueur se trouvait au dernier relevé. */
    private final Map<UUID, Set<Id>> inside = new HashMap<>();
    private int beats;

    Exploration(MinecraftServer server, SpaceSimulation simulation, Sites sites, EventServiceImpl events) {
        this.events = events;
        this.sites = sites;
        this.server = server;
        this.simulation = simulation;
    }

    private double time() {
        return simulation.clock().time();
    }

    Sites sites() {
        return sites;
    }

    public Optional<Anchor> anchor(String key) {
        return SiteKeys.anchor(key, sites::get, Definitions.fields(), this::wreck);
    }

    public Component name(String key) {
        if (SiteKeys.isWreck(key)) {
            return Component.translatable("destination.eriniumspace.wreck");
        }
        return SiteKeys.asteroid(key, Definitions.fields())
                .<Component>map(ref -> Component.translatable("destination.eriniumspace.asteroid", ref.field().name(),
                        ref.index()))
                .orElseGet(() -> Component.translatable("destination.eriniumspace.lost"));
    }

    private List<Integer> nearest(AsteroidField field, SpacePos from, int count, double within) {
        double time = time();
        record Near(int index, double distance) {
        }
        return IntStream.range(0, field.count())
                .mapToObj(i -> new Near(i,
                        field.asteroid(i).anchor().position(Definitions.universe(), time).distanceTo(from)))
                .filter(near -> near.distance() <= within)
                .sorted(Comparator.comparingDouble(Near::distance)).limit(count).map(Near::index).toList();
    }

    private List<AsteroidField> fields() {
        return Definitions.fields().stream()
                .filter(field -> Definitions.universe().body(field.around()).isPresent()).toList();
    }

    /** L'orbite d'un événement telle que le prototype la comprend. */
    private static Optional<Anchor> orbit(SpaceEventImpl event) {
        return event.anchor() == null ? Optional.empty() : LegacyBodies.anchor(event.anchor())
                .filter(at -> Definitions.universe().body(at.body()).isPresent());
    }

    private List<SpaceEventImpl> wrecks() {
        return events.running().stream()
                .filter(e -> e.type().equals(PrototypeEvents.WRECK) && orbit(e).isPresent()).toList();
    }

    /** L'orbite de l'épave de cette clé, tant que son événement dure. */
    private Optional<Anchor> wreck(String key) {
        return wrecks().stream().filter(e -> key.equals(SiteKeys.wreck(e.id()))).findFirst()
                .flatMap(Exploration::orbit);
    }

    /** Ce que la carte propose depuis {@code from} : lieux déjà visités, épaves signalées, astéroïdes proches. */
    public List<Destination> listed(SpacePos from) {
        List<Destination> found = new ArrayList<>();
        wrecks().forEach(e -> found.add(new Destination.Site(SiteKeys.wreck(e.id()))));
        sites.all().stream().sorted(Comparator.comparingDouble(Site::createdAt).reversed()).limit(12)
                .forEach(site -> found.add(new Destination.Site(site.key())));
        for (AsteroidField field : fields()) {
            nearest(field, from, LISTED, Double.MAX_VALUE)
                    .forEach(i -> found.add(new Destination.Site(field.key(i))));
        }
        return found.stream().distinct().toList();
    }

    public List<Zone> zones() {
        return Definitions.zones().stream()
                .filter(zone -> Definitions.universe().body(zone.around()).isPresent()).toList();
    }

    // Lieux visités

    /** Le pas de tir de ce lieu, qu'on construit à la première visite ; vide si le lieu n'existe plus. */
    public Optional<BlockPos> open(ServerLevel space, String key) {
        Anchor anchor = anchor(key).orElse(null);
        if (anchor == null) {
            return Optional.empty();
        }
        Site site = sites.materialise(key, key, anchor, time(),
                SpaceConfig.SITE_LIFETIME_SECONDS.get());
        BlockPos centre = Stations.dock(site.parcel());
        space.getChunkAt(centre);
        if (site.pad() != null) {
            BlockPos known = new BlockPos(site.pad().x(), site.pad().y(), site.pad().z());
            BlockPos pad = Arrival.restorePad(space, known);
            if (!pad.equals(known)) {
                sites.built(key, spot(pad));
            }
            return Optional.of(pad);
        }
        Optional<BlockPos> built = SiteKeys.isWreck(key)
                ? Optional.of(buildWreck(space, centre, key.hashCode()))
                : SiteKeys.asteroid(key, Definitions.fields())
                        .map(ref -> buildAsteroid(space, centre, ref.field(), ref.index()));
        built.ifPresent(pad -> sites.built(key, spot(pad)));
        return built;
    }

    private static Site.Spot spot(BlockPos pos) {
        return new Site.Spot(pos.getX(), pos.getY(), pos.getZ());
    }

    private static BlockState block(Id id) {
        Block block = ForgeRegistries.BLOCKS
                .getValue(ResourceLocation.fromNamespaceAndPath(id.namespace(), id.path()));
        return block == null || block == Blocks.AIR ? Blocks.STONE.defaultBlockState() : block.defaultBlockState();
    }

    private BlockPos buildAsteroid(ServerLevel space, BlockPos centre, AsteroidField field, int index) {
        AsteroidField.Asteroid asteroid = field.asteroid(index);
        int top = 0;
        for (AsteroidShape.Block b : AsteroidShape.of(asteroid.seed(), asteroid.size(), field.rock(), field.ores())) {
            space.setBlock(centre.offset(b.x(), b.y(), b.z()), block(b.id()), 2);
            if (b.x() == 0 && b.z() == 0) {
                top = Math.max(top, b.y());
            }
        }
        // Un accostage plat au sommet : un socle de 3 par 3 et le pas de tir au milieu.
        BlockPos floor = centre.above(top);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                space.setBlock(floor.offset(x, 0, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
                for (int y = 1; y <= 3; y++) {
                    space.setBlock(floor.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
        BlockPos pad = floor.above();
        space.setBlock(pad, SpaceContent.LAUNCH_PAD.get().defaultBlockState(), 3);
        return pad;
    }

    private static BlockPos buildWreck(ServerLevel space, BlockPos centre, int seed) {
        Random random = new Random(seed);
        for (int x = -3; x <= 3; x++) {
            for (int z = -6; z <= 6; z++) {
                boolean core = Math.abs(x) <= 1 && Math.abs(z) <= 1;
                if (core || random.nextInt(8) > 0) {
                    space.setBlock(centre.offset(x, -1, z), (random.nextInt(5) == 0 ? Blocks.CRACKED_STONE_BRICKS
                            : Blocks.LIGHT_GRAY_CONCRETE).defaultBlockState(), 2);
                }
                // Des pans de coque encore debout.
                if (Math.abs(x) == 3 && random.nextInt(3) > 0) {
                    int height = 1 + random.nextInt(3);
                    for (int y = 0; y < height; y++) {
                        space.setBlock(centre.offset(x, y, z), (random.nextInt(4) == 0 ? Blocks.IRON_BARS
                                : Blocks.GRAY_CONCRETE).defaultBlockState(), 2);
                    }
                }
            }
        }
        BlockPos chest = centre.offset(0, 0, -5);
        space.setBlock(chest.below(), Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState(), 2);
        space.setBlock(chest, Blocks.CHEST.defaultBlockState(), 2);
        if (space.getBlockEntity(chest) instanceof ChestBlockEntity container) {
            container.setLootTable(WRECK_LOOT, random.nextLong());
        }
        space.setBlock(centre, SpaceContent.LAUNCH_PAD.get().defaultBlockState(), 3);
        return centre;
    }

    /** Le pas de tir du lieu occupant cette parcelle, pour y ramener qui en tombe. */
    @Nullable
    BlockPos padAt(int parcel) {
        Site site = sites.atParcel(parcel).orElse(null);
        if (site == null) {
            return null;
        }
        return site.pad() == null ? Stations.dock(site.parcel()).above(30)
                : new BlockPos(site.pad().x(), site.pad().y(), site.pad().z());
    }

    // Événements

    public static Component describe(Id type, @Nullable fr.eriniumgroup.space.core.motion.Anchor anchor) {
        String key = "event." + type.namespace() + "." + type.path();
        String body = anchor == null || !anchor.around().kind().equals(Ref.BODY) ? ""
                : Definitions.universe().body(Id.parse(anchor.around().key())).map(Body::name).orElse("");
        return Component.translatable(key, body);
    }

    /** Un événement commence : le prototype annonce les siens, et eux seuls. */
    void announce(SpaceEvent event) {
        if (PrototypeEvents.prototype(event.type())) {
            server.getPlayerList()
                    .broadcastSystemMessage(describe(event.type(), event.anchor().orElse(null)), false);
        }
    }

    // Battement, une fois par seconde

    void beat() {
        beats++;
        warnZones();
        if (beats % 2 == 0) {
            sendSky();
        }
        if (beats % 60 == 0) {
            forgetExpired();
        }
    }

    private void warnZones() {
        List<Zone> zones = zones();
        double time = time();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            SpacePos at = player.level().dimension() == SpaceDimension.KEY
                    ? SpaceServer.get().positionOf(player).orElse(null) : null;
            Set<Id> now = at == null ? Set.of() : zones.stream()
                    .filter(zone -> zone.contains(Definitions.universe(), time, at)).map(Zone::id)
                    .collect(Collectors.toSet());
            Set<Id> before = inside.put(player.getUUID(), now);
            zones.stream().filter(zone -> now.contains(zone.id()) && (before == null || !before.contains(zone.id())))
                    .forEach(zone -> player.displayClientMessage(
                            Component.literal(zone.name() + " : " + zone.warning()), false));
        }
    }

    private void sendSky() {
        double time = time();
        List<SpaceEventImpl> active = events.running();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level().dimension() != SpaceDimension.KEY) {
                continue;
            }
            SpacePos at = SpaceServer.get().positionOf(player).orElse(null);
            if (at == null) {
                continue;
            }
            List<SpaceNetwork.SkyObject> objects = new ArrayList<>();
            for (SpaceEventImpl event : active) {
                if (PrototypeEvents.prototype(event.type())) {
                    orbit(event).ifPresent(orbit -> objects.add(new SpaceNetwork.SkyObject(
                            event.type().equals(PrototypeEvents.COMET) ? SpaceNetwork.SkyObject.COMET
                                    : SpaceNetwork.SkyObject.WRECK, 0, orbit)));
                }
            }
            for (AsteroidField field : fields()) {
                for (int i : nearest(field, at, DRAWN, SIGHT)) {
                    AsteroidField.Asteroid asteroid = field.asteroid(i);
                    objects.add(new SpaceNetwork.SkyObject(SpaceNetwork.SkyObject.ASTEROID, asteroid.size(),
                            asteroid.anchor()));
                }
            }
            SpaceNetwork.sendSky(player, objects);
        }
    }

    /** Un lieu que personne n'a modifié finit par disparaître, sauf si quelqu'un y est ou y va. */
    private void forgetExpired() {
        ServerLevel space = server.getLevel(SpaceDimension.KEY);
        for (Site site : sites.expired(time())) {
            Destination here = new Destination.Site(site.key());
            boolean used = SpaceServer.get().shuttles().headsTo(here)
                    || space != null && space.players().stream()
                            .anyMatch(p -> Parcels.indexAt(p.getBlockX(), p.getBlockZ()) == site.parcel());
            if (!used) {
                sites.forget(site.key());
            }
        }
    }

    void forget(UUID player) {
        inside.remove(player);
    }
}
