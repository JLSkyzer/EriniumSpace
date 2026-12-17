package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/**
 * Les passages d'un monde à l'autre que le client masque par une entrée d'atmosphère. Le serveur charge d'abord
 * l'arrivée avec un ticket, sans jamais bloquer le tick, puis revérifie tout et téléporte. Le premier passager
 * mène : s'il ne peut plus partir, personne ne part.
 */
final class Transits {
    /** Le temps que le client arrive au blanc : un passage plus tôt se verrait. */
    private static final int MINIMUM_TICKS = 44;
    /** Au-delà, l'arrivée ne se chargera pas : on renonce. En temps réel, les tests tournent plus vite que 20 Hz. */
    private static final long MAXIMUM_NANOS = 30_000_000_000L;
    private static final int LOADED_RADIUS = 2;
    /** Une clé par passage : à clé égale, deux passages vers le même lieu partageraient un seul ticket. */
    private static final TicketType<Integer> TICKET =
            TicketType.create("eriniumspace_transit", Comparator.<Integer>naturalOrder(), 20 * 60);
    private static int sequence;

    private static final class Transit {
        private final List<UUID> passengers;
        private final ServerLevel from;
        private final ServerLevel to;
        private final ChunkPos at;
        private final Predicate<ServerPlayer> valid;
        private final Consumer<List<ServerPlayer>> move;
        private final long started = System.nanoTime();
        private final int ticket = ++sequence;
        private int ticks;
        private int loadedAfter = -1;

        private Transit(List<UUID> passengers, ServerLevel from, ServerLevel to, ChunkPos at,
                Predicate<ServerPlayer> valid, Consumer<List<ServerPlayer>> move) {
            this.passengers = passengers;
            this.from = from;
            this.to = to;
            this.at = at;
            this.valid = valid;
            this.move = move;
        }
    }

    private final MinecraftServer server;
    private final List<Transit> transits = new ArrayList<>();

    Transits(MinecraftServer server) {
        this.server = server;
    }

    boolean pending(UUID player) {
        return transits.stream().anyMatch(t -> t.passengers.contains(player));
    }

    /** {@code passengers} partent tous du même monde ; {@code valid} est revérifié jusqu'au départ. */
    void begin(List<ServerPlayer> passengers, ServerLevel to, BlockPos at, Predicate<ServerPlayer> valid,
            Consumer<List<ServerPlayer>> move) {
        Transit transit = new Transit(new ArrayList<>(passengers.stream().map(ServerPlayer::getUUID).toList()),
                passengers.get(0).serverLevel(), to, new ChunkPos(at), valid, move);
        to.getChunkSource().addRegionTicket(TICKET, transit.at, LOADED_RADIUS + 1, transit.ticket);
        transits.add(transit);
        passengers.forEach(p -> SpaceNetwork.transit(p, SpaceNetwork.TRANSIT_START, to.dimension().location()));
    }

    void tick() {
        for (Transit transit : List.copyOf(transits)) {
            SpaceServer.guard("transit", () -> tick(transit));
        }
    }

    private void tick(Transit transit) {
        transit.ticks++;
        UUID leader = transit.passengers.get(0);
        for (UUID id : List.copyOf(transit.passengers)) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || player.serverLevel() != transit.from
                    || !transit.valid.test(player)) {
                if (id.equals(leader)) {
                    cancel(transit, "leader left");
                    return;
                }
                transit.passengers.remove(id);
                abort(player);
            }
        }
        boolean loaded = loaded(transit);
        if (loaded && transit.loadedAfter < 0) {
            transit.loadedAfter = (int) ((System.nanoTime() - transit.started) / 1_000_000);
        }
        if (loaded && transit.ticks >= MINIMUM_TICKS) {
            depart(transit);
        } else if (System.nanoTime() - transit.started > MAXIMUM_NANOS) {
            cancel(transit, "arrival chunks not loaded in time");
        }
    }

    private static boolean loaded(Transit transit) {
        for (int x = -LOADED_RADIUS; x <= LOADED_RADIUS; x++) {
            for (int z = -LOADED_RADIUS; z <= LOADED_RADIUS; z++) {
                if (transit.to.getChunkSource().getChunkNow(transit.at.x + x, transit.at.z + z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private void depart(Transit transit) {
        List<ServerPlayer> passengers = transit.passengers.stream()
                .map(id -> server.getPlayerList().getPlayer(id)).filter(Objects::nonNull).toList();
        transits.remove(transit);
        passengers.forEach(p -> SpaceNetwork.transit(p, SpaceNetwork.TRANSIT_SWAP, transit.to.dimension().location()));
        long start = System.nanoTime();
        try {
            transit.move.accept(passengers);
        } catch (RuntimeException e) {
            passengers.forEach(this::abort);
            throw e;
        } finally {
            release(transit);
        }
        EriniumSpace.LOGGER.info("[transit] to {}: chunks ready after {} ms, departed after {} ticks, move took {} ms",
                transit.to.dimension().location(), transit.loadedAfter, transit.ticks,
                (System.nanoTime() - start) / 1_000_000);
    }

    private void cancel(Transit transit, String reason) {
        transits.remove(transit);
        release(transit);
        transit.passengers.forEach(id -> abort(server.getPlayerList().getPlayer(id)));
        EriniumSpace.LOGGER.info("[transit] to {} cancelled: {}", transit.to.dimension().location(), reason);
    }

    private void release(Transit transit) {
        transit.to.getChunkSource().removeRegionTicket(TICKET, transit.at, LOADED_RADIUS + 1, transit.ticket);
    }

    private void abort(ServerPlayer player) {
        if (player != null) {
            SpaceNetwork.transit(player, SpaceNetwork.TRANSIT_ABORT, player.level().dimension().location());
            player.displayClientMessage(Component.translatable("message.eriniumspace.shuttle.entry_aborted"), false);
        }
    }

    /** Déconnexion ou réapparition : ce joueur n'est plus du voyage. */
    void forget(UUID player) {
        for (Transit transit : List.copyOf(transits)) {
            if (transit.passengers.get(0).equals(player)) {
                transit.passengers.remove(player);
                cancel(transit, "leader gone");
            } else {
                transit.passengers.remove(player);
            }
        }
    }
}
