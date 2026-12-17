package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.stations.Silhouette;
import fr.eriniumgroup.space.core.stations.MirrorCell;
import fr.eriniumgroup.space.core.stations.Parcels;
import fr.eriniumgroup.space.core.stations.Station;
import fr.eriniumgroup.space.core.stations.StationMirror;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/** Les stations dans le jeu : quai, arrivée, retour de qui sort des limites, copie des blocs. */
public final class Stations {
    private final MinecraftServer server;
    private final StationBook registry;
    private final StationMirror mirror;
    private final Executor background;
    /** Les parcelles occupées par une cabine de navette. */
    private final IntPredicate cabins;
    /** Le pas de tir du lieu (astéroïde, épave) d'une parcelle, ou {@code null}. */
    private final IntFunction<BlockPos> sites;
    /** Les parcelles déjà données, et qui se tient dans une région qui n'est pas du prototype. */
    private final IntPredicate allocated;
    private final Predicate<ServerPlayer> elsewhere;
    /** La parcelle à laquelle chaque joueur présent dans l'espace est rattaché ; 0 : le pont d'observation. */
    private final Map<UUID, Integer> attached = new HashMap<>();

    Stations(MinecraftServer server, StationBook registry, StationMirror mirror, Executor background,
            IntPredicate cabins, IntFunction<BlockPos> sites, IntPredicate allocated,
            Predicate<ServerPlayer> elsewhere) {
        this.allocated = allocated;
        this.elsewhere = elsewhere;
        this.cabins = cabins;
        this.sites = sites;
        this.server = server;
        this.registry = registry;
        this.mirror = mirror;
        this.background = background;
    }

    public StationBook registry() {
        return registry;
    }

    private ServerLevel level() {
        ServerLevel level = server.getLevel(SpaceDimension.KEY);
        if (level == null) {
            throw new IllegalArgumentException("the space dimension is missing");
        }
        return level;
    }

    public static BlockPos dock(int parcel) {
        return new BlockPos(Parcels.centerX(parcel), Parcels.DOCK_Y, Parcels.centerZ(parcel));
    }

    /** Crée la station sur une orbite voisine de {@code near} et bâtit son quai. */
    public Station create(UUID owner, String name, Anchor near) {
        OrbitElements orbit = near.orbit();
        // Un décalage de quelques centaines de blocs par station : voisines, sans se superposer.
        double phase = orbit.meanAnomalyAtEpoch() + 0.012 * (1 + registry.all().size() % 500);
        Anchor anchor = new Anchor(near.body(), new OrbitElements(orbit.semiMajorAxis(), orbit.eccentricity(),
                orbit.inclination(), orbit.ascendingNode(), orbit.argumentOfPeriapsis(), phase, orbit.period()));
        ServerLevel level = level();
        Station station = registry.create(owner, name, anchor, SpaceConfig.MAX_STATIONS.get());
        buildDock(level, station.parcel());
        return station;
    }

    /** Les silhouettes connues, calculées hors du fil du serveur. */
    private final Map<UUID, byte[]> silhouettes = new ConcurrentHashMap<>();
    private final AtomicLong silhouetteRevision = new AtomicLong();

    /** Change dès que la liste ou une silhouette change. */
    long revision() {
        return registry.revision() * 1_000_003 + silhouetteRevision.get();
    }

    byte[] silhouette(UUID station) {
        return silhouettes.getOrDefault(station, new byte[] {4});
    }

    void refreshSilhouettes() {
        registry.all().forEach(station -> background.execute(() -> refresh(station)));
    }

    /** Les stations modifiées dont la silhouette reste à refaire : une grosse station s'enregistre chunk par chunk. */
    private final Set<UUID> stale = ConcurrentHashMap.newKeySet();

    void refreshStale() {
        for (UUID id : List.copyOf(stale)) {
            stale.remove(id);
            registry.get(id).ifPresent(station -> background.execute(() -> refresh(station)));
        }
    }

    private void refresh(Station station) {
        BlockPos dock = dock(station.parcel());
        List<String> problems = new ArrayList<>();
        byte[] shape = Silhouette.of(mirror.load(station.id(), problems), dock.getX(), dock.getY(), dock.getZ(), 2000);
        problems.forEach(problem -> EriniumSpace.LOGGER.warn("{}", problem));
        if (!Arrays.equals(shape, silhouettes.put(station.id(), shape))) {
            silhouetteRevision.incrementAndGet();
        }
    }

    void buildDock(ServerLevel level, int parcel) {
        BlockPos dock = dock(parcel);
        level.getChunkAt(dock);
        SpaceDimension.buildDeck(level, dock, Parcels.DOCK_RADIUS);
        BlockPos pad = dock.offset(2, 1, 0);
        if (level.getBlockState(pad).isAir()) {
            level.setBlockAndUpdate(pad, SpaceContent.LAUNCH_PAD.get().defaultBlockState());
        }
    }

    public void sendTo(ServerPlayer player, Station station) {
        ServerLevel level = level();
        buildDock(level, station.parcel());
        arrive(player, level, station.parcel());
    }

    void arrive(ServerPlayer player, ServerLevel level, int parcel) {
        BlockPos dock = dock(parcel);
        attached.put(player.getUUID(), parcel);
        Vec3 at = Arrival.near(level, dock.above(), dock, Vec3.atBottomCenterOf(dock.above()));
        player.teleportTo(level, at.x, at.y, at.z, player.getYRot(), player.getXRot());
        player.resetFallDistance();
    }

    /** Rattache le joueur à une parcelle avant de l'y transporter, pour que les limites s'appliquent à la bonne. */
    void enter(ServerPlayer player, int parcel) {
        attached.put(player.getUUID(), parcel);
    }

    void forget(UUID player) {
        attached.remove(player);
    }

    /** Ramène au quai qui est sorti de sa parcelle ; qui n'a plus rien à faire où il est est renvoyé chez lui. */
    void keepInBounds(Consumer<ServerPlayer> evict) {
        ServerLevel level = server.getLevel(SpaceDimension.KEY);
        if (level == null) {
            return;
        }
        for (ServerPlayer player : List.copyOf(level.players())) {
            int parcel = attached.computeIfAbsent(player.getUUID(),
                    id -> Parcels.indexAt(player.getBlockX(), player.getBlockZ()));
            Station station = registry.atParcel(parcel).orElse(null);
            boolean cabin = cabins.test(parcel);
            boolean free = player.isSpectator() || player.isCreative() && player.hasPermissions(2);
            // Les régions des mods et le reste de la dimension ne relèvent pas des parcelles du prototype.
            if (free || elsewhere.test(player) || parcel != 0 && !allocated.test(parcel)) {
                attached.put(player.getUUID(), Parcels.indexAt(player.getBlockX(), player.getBlockZ()));
                continue;
            }
            BlockPos site = station == null && !cabin ? sites.apply(parcel) : null;
            if (site != null) {
                // Tombé dans le vide ou sorti de la parcelle : retour au pas de tir.
                if (player.getBlockY() < Parcels.DOCK_Y - 48 || player.getBlockY() > Parcels.HEIGHT
                        || Parcels.indexAt(player.getBlockX(), player.getBlockZ()) != parcel) {
                    attached.put(player.getUUID(), parcel);
                    player.teleportTo(level, site.getX() + 0.5, site.getY() + 1, site.getZ() + 0.5,
                            player.getYRot(), player.getXRot());
                    player.resetFallDistance();
                }
            } else if (cabin) {
                if (!Shuttles.insideCabin(parcel, player.blockPosition())) {
                    arrive(player, level, parcel);
                }
            } else if (parcel != 0 && (station == null || !station.mayVisit(player.getUUID()))) {
                attached.remove(player.getUUID());
                evict.accept(player);
            } else if (!Parcels.contains(parcel, player.getBlockX(), player.getBlockY(), player.getBlockZ())) {
                buildDock(level, parcel);
                arrive(player, level, parcel);
            }
        }
    }

    /** Recopie la colonne enregistrée par le jeu ; l'écriture se fait hors du fil du serveur. */
    void capture(ServerLevel level, LevelChunk chunk) {
        Station station = registry.atParcel(Parcels.indexAt(chunk.getPos().getMiddleBlockX(),
                chunk.getPos().getMiddleBlockZ())).orElse(null);
        if (station == null) {
            return;
        }
        Map<StationMirror.CellPos, MirrorCell> cells = StationBlocks.capture(level, chunk, station);
        background.execute(() -> {
            try {
                mirror.save(station.id(), cells);
                stale.add(station.id());
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Cannot mirror station {}", station.id(), e);
            }
        });
    }

    public record Restore(int placed, int kept, List<String> problems) {
    }

    /** @param source le miroir actuel, ou celui d'une sauvegarde pour revenir avant des dégâts */
    public Restore restore(Station station, StationMirror source) {
        ServerLevel level = level();
        List<String> problems = new ArrayList<>();
        Map<StationMirror.CellPos, MirrorCell> cells = source.load(station.id(), problems);
        cells.keySet().forEach(cell -> level.getChunk(cell.x(), cell.z()));
        StationBlocks.Restored result = StationBlocks.restore(level, cells);
        problems.addAll(result.problems());
        return new Restore(result.placed(), result.kept(), problems);
    }

    /** La station disparaît du registre et de la carte ; ses blocs restent dans le monde, hors d'atteinte. */
    public void delete(Station station) {
        registry.delete(station.id());
        background.execute(() -> mirror.delete(station.id()));
    }
}
