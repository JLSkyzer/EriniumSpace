package fr.eriniumgroup.space.server;

import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.entity.player.Player;
import java.util.Optional;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.transit.TransitRequest;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Predicate;
import fr.eriniumgroup.space.config.SpaceConfig;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * Les passages d'un monde à l'autre que le client masque. Le serveur charge d'abord l'arrivée avec un ticket, sans
 * jamais bloquer le tick, puis revérifie tout et déplace. Le premier passager mène : s'il ne peut plus partir, personne
 * ne part.
 */
final class Transits implements TransitService {
    /** Au-delà, l'arrivée ne se chargera pas : on renonce. En temps réel, les tests tournent plus vite que 20 Hz. */
    private static final long MAXIMUM_NANOS = 30_000_000_000L;
    /** Une clé par passage : à clé égale, deux passages vers le même lieu partageraient un seul ticket. */
    private static final TicketType<Integer> TICKET =
            TicketType.create("eriniumspace_transit", Comparator.<Integer>naturalOrder(), 20 * 60);
    private static int sequence;

    private static final class Transit {
        private final Map<UUID, Entity> passengers = new LinkedHashMap<>();
        private final CompletableFuture<List<Entity>> done = new CompletableFuture<>();
        private final long started = System.nanoTime();
        private final int ticket = ++sequence;
        private UUID leader;
        private ServerLevel from;
        private ServerLevel to;
        private BlockPos arrival;
        private int radius;
        private Predicate<Entity> valid;
        private Consumer<List<Entity>> move;
        private int ticks;
        private int minimumTicks;
        private ResourceLocation effect;
        private CompoundTag effectData;

        private ChunkPos at() {
            return new ChunkPos(arrival);
        }
    }

    private final MinecraftServer server;
    private final List<Transit> transits = new ArrayList<>();

    Transits(MinecraftServer server) {
        this.server = server;
    }

    private void onServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    /**
     * Vrai si un passage en cours part de ce monde ou y arrive : le fermer le ferait lâcher à l'arrivée ou perdre ses
     * passagers. Fil du serveur.
     */
    boolean involves(ResourceKey<Level> world) {
        return transits.stream().anyMatch(t -> t.from.dimension().equals(world) || t.to.dimension().equals(world));
    }

    @Override
    public boolean pending(UUID entity) {
        onServerThread();
        return transits.stream().anyMatch(t -> t.passengers.containsKey(entity));
    }

    @Override
    public TransitRequest request(ServerLevel to, BlockPos at) {
        onServerThread();
        return new Request(Objects.requireNonNull(to, "to"), Objects.requireNonNull(at, "at").immutable());
    }

    private final class Request implements TransitRequest {
        private final ServerLevel to;
        private final BlockPos at;
        private final List<Entity> passengers = new ArrayList<>();
        private Predicate<Entity> valid = Entity::isAlive;
        private Consumer<List<Entity>> move;
        private int radius = 1;
        /** Les ticks d'attente demandés, ou -1 : ceux du serveur. */
        private int minimumTicks = -1;
        private ResourceLocation effect;
        private CompoundTag effectData = new CompoundTag();
        private boolean used;

        private Request(ServerLevel to, BlockPos at) {
            this.to = to;
            this.at = at;
        }

        @Override
        public TransitRequest passengers(Collection<? extends Entity> who) {
            who.forEach(entity -> passengers.add(Objects.requireNonNull(entity, "passenger")));
            return this;
        }

        @Override
        public TransitRequest validIf(Predicate<Entity> stillValid) {
            valid = Objects.requireNonNull(stillValid, "stillValid");
            return this;
        }

        @Override
        public TransitRequest mover(Consumer<List<Entity>> value) {
            move = Objects.requireNonNull(value, "move");
            return this;
        }

        @Override
        public TransitRequest effect(@Nullable Id value, CompoundTag data) {
            // Les voiles se déclarent côté client : le serveur transmet le nom sans savoir s'il existe là-bas.
            effectData = Objects.requireNonNull(data, "data").copy();
            effect = value == null ? null
                    : ResourceLocation.fromNamespaceAndPath(value.namespace(), value.path());
            return this;
        }

        @Override
        public TransitRequest preload(int chunkRadius) {
            if (chunkRadius < 0) {
                throw new IllegalArgumentException("negative preload radius " + chunkRadius);
            }
            radius = chunkRadius;
            return this;
        }

        @Override
        public TransitRequest minimumTicks(int ticks) {
            if (ticks < 0) {
                throw new IllegalArgumentException("negative minimum ticks " + ticks);
            }
            minimumTicks = ticks;
            return this;
        }

        @Override
        public CompletionStage<List<Entity>> start() {
            onServerThread();
            if (used) {
                throw new IllegalStateException("a transit request is used once");
            }
            if (passengers.isEmpty()) {
                throw new IllegalStateException("a transit needs a passenger");
            }
            if (passengers.stream().map(Entity::level).distinct().count() > 1) {
                throw new IllegalArgumentException("passengers of a transit must start from the same world");
            }
            if (passengers.stream().anyMatch(entity -> pending(entity.getUUID()))) {
                throw new IllegalStateException("a passenger is already in transit");
            }
            used = true;
            Transit transit = new Transit();
            passengers.forEach(entity -> transit.passengers.put(entity.getUUID(), entity));
            transit.leader = passengers.get(0).getUUID();
            transit.from = (ServerLevel) passengers.get(0).level();
            transit.to = to;
            transit.arrival = at;
            transit.radius = radius;
            transit.effect = effect;
            transit.effectData = effectData;
            transit.valid = valid;
            transit.move = move != null ? move : who -> who.forEach(entity -> teleport(entity, to, at));
            // Le temps que le client arrive au blanc : un passage de joueur plus tôt se verrait.
            transit.minimumTicks = minimumTicks >= 0 ? minimumTicks
                    : passengers.stream().anyMatch(ServerPlayer.class::isInstance)
                            ? SpaceConfig.PLAYER_TRANSIT_TICKS.get() : 1;
            to.getChunkSource().addRegionTicket(TICKET, transit.at(), radius + 2, transit.ticket);
            transits.add(transit);
            passengers.forEach(entity -> announce(entity, SpaceNetwork.TRANSIT_START, to, transit));
            return transit.done.minimalCompletionStage();
        }
    }

    /** À l'endroit demandé, sans tourner l'entité. */
    static void teleport(Entity entity, ServerLevel to, BlockPos at) {
        unbound(entity);
        entity.stopRiding();
        entity.teleportTo(to, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Set.of(), entity.getYRot(),
                entity.getXRot());
        entity.resetFallDistance();
    }

    /** Un déplacement du moteur n'est pas une sortie : la région quittée ne doit pas ramener le joueur. */
    /** Au point d'apparition du monde : un lieu sûr, où personne ne reste dans le vide. */
    static void toSpawn(ServerPlayer player) {
        ServerLevel overworld = player.server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        overworld.getChunkAt(spawn);
        BlockPos top = overworld.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn);
        unbound(player);
        player.teleportTo(overworld, top.getX() + 0.5, top.getY(), top.getZ() + 0.5, 0, 0);
        player.resetFallDistance();
    }

    /** À son point de réapparition s'il en a un d'utilisable, sinon à celui du monde. */
    static void toRespawn(ServerPlayer player) {
        BlockPos at = player.getRespawnPosition();
        ServerLevel level = player.server.getLevel(player.getRespawnDimension());
        SpaceServer space = SpaceServer.get();
        if (level == null && at != null && space != null && player.server.isSameThread()) {
            // Son lit est dans un monde que le moteur a déchargé : il le rouvre au lieu de l'envoyer au point d'apparition.
            level = space.dimensions().reopenNow(player.getRespawnDimension()).orElse(null);
        }
        Optional<Vec3> place = at == null || level == null ? Optional.empty() : Player.findRespawnPositionAndUseSpawnBlock(
                level, at, player.getRespawnAngle(), player.isRespawnForced(), true);
        if (place.isEmpty()) {
            toSpawn(player);
            return;
        }
        unbound(player);
        player.stopRiding();
        player.teleportTo(level, place.get().x, place.get().y, place.get().z, player.getRespawnAngle(), 0);
        player.resetFallDistance();
    }

    static void unbound(Entity entity) {
        SpaceServer space = SpaceServer.get();
        if (space != null && entity instanceof ServerPlayer) {
            space.regions().forget(entity.getUUID());
        }
    }

    private static void announce(Entity entity, byte stage, ServerLevel world, Transit transit) {
        if (entity instanceof ServerPlayer player) {
            SpaceNetwork.transit(player, stage, world.dimension().location(), transit.effect, transit.effectData);
        }
    }

    void tick() {
        for (Transit transit : List.copyOf(transits)) {
            SpaceServer.guard("transit", () -> tick(transit));
        }
    }

    private boolean present(Transit transit, Entity entity) {
        return !entity.isRemoved() && entity.level() == transit.from && (!(entity instanceof ServerPlayer)
                || server.getPlayerList().getPlayer(entity.getUUID()) == entity);
    }

    private void tick(Transit transit) {
        transit.ticks++;
        for (Entity entity : List.copyOf(transit.passengers.values())) {
            if (!present(transit, entity)
                    || !ModCalls.allows("transit check", () -> transit.valid.test(entity))) {
                if (entity.getUUID().equals(transit.leader)) {
                    cancel(transit, "leader left");
                    return;
                }
                transit.passengers.remove(entity.getUUID());
                abort(entity, transit);
            }
        }
        boolean loaded = loaded(transit);
        if (transit.ticks >= transit.minimumTicks && loaded) {
            depart(transit);
        } else if (!loaded && System.nanoTime() - transit.started > MAXIMUM_NANOS) {
            cancel(transit, "arrival chunks not loaded in time");
        }
    }

    private static boolean loaded(Transit transit) {
        ChunkPos at = transit.at();
        for (int x = -transit.radius; x <= transit.radius; x++) {
            for (int z = -transit.radius; z <= transit.radius; z++) {
                if (transit.to.getChunkSource().getChunkNow(at.x + x, at.z + z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private void depart(Transit transit) {
        List<Entity> leaving = List.copyOf(transit.passengers.values());
        transits.remove(transit);
        leaving.forEach(Transits::unbound);
        leaving.forEach(entity -> announce(entity, SpaceNetwork.TRANSIT_SWAP, transit.to, transit));
        long start = System.nanoTime();
        try {
            transit.move.accept(leaving);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Transit to {} failed", transit.to.dimension().location(), e);
            leaving.forEach(entity -> abort(entity, transit));
            release(transit);
            transit.done.complete(List.of());
            return;
        }
        release(transit);
        if (transit.from == transit.to) {
            leaving.forEach(entity -> announce(entity, SpaceNetwork.TRANSIT_ARRIVED, transit.to, transit));
        }
        EriniumSpace.LOGGER.info("[transit] to {}: departed after {} ticks, move took {} ms",
                transit.to.dimension().location(), transit.ticks, (System.nanoTime() - start) / 1_000_000);
        // Une entité qui change de monde est recréée là-bas : on rend la nouvelle.
        transit.done.complete(leaving.stream().map(entity -> {
            Entity now = entity.isRemoved() ? Convert.entity(server, entity.getUUID()) : entity;
            return now != null ? now : entity;
        }).toList());
    }

    private void cancel(Transit transit, String reason) {
        transits.remove(transit);
        release(transit);
        transit.passengers.values().forEach(entity -> abort(entity, transit));
        EriniumSpace.LOGGER.info("[transit] to {} cancelled: {}", transit.to.dimension().location(), reason);
        transit.done.complete(List.of());
    }

    private void release(Transit transit) {
        transit.to.getChunkSource().removeRegionTicket(TICKET, transit.at(), transit.radius + 2, transit.ticket);
    }

    private void abort(Entity entity, Transit transit) {
        if (entity instanceof ServerPlayer player && server.getPlayerList().getPlayer(player.getUUID()) != null) {
            announce(player, SpaceNetwork.TRANSIT_ABORT, player.serverLevel(), transit);
        }
    }
}
