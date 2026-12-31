package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Throttle;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.universe.SpaceContext;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.view.Fragments;
import fr.eriniumgroup.space.core.view.ViewCodec;
import fr.eriniumgroup.space.core.view.ViewData;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * Ce qu'un client demande. Rien n'est cru : le véhicule et le lieu doivent lui être visibles, et le droit de commander
 * et d'y aller est revérifié. Un véhicule caché se refuse comme un véhicule qui n'existe pas.
 */
final class ClientRequests {
    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final Map<UUID, Integer> asked = new HashMap<>();
    private final Map<UUID, Integer> listed = new HashMap<>();
    /** Les demandes en morceaux, par joueur. */
    private final Map<UUID, Fragments.Joiner> joining = new HashMap<>();
    /** Un client modifié envoie ce qu'il veut, aussi vite qu'il veut : le journal n'en dit pas tout. */
    private final Throttle unreadable = new Throttle(10_000);

    ClientRequests(SpaceServer space) {
        this.space = space;
    }

    /** Appelé chaque seconde. */
    void tick() {
        asked.clear();
        listed.clear();
    }

    /** Rassemble une demande trop grosse pour un paquet, sans dépasser la taille que le serveur accepte. */
    void part(ServerPlayer player, int sequence, int index, int count, byte[] bytes) {
        joining.computeIfAbsent(player.getUUID(), id -> new Fragments.Joiner())
                .add(sequence, index, count, bytes, SpaceConfig.MAX_REQUEST_BYTES.get())
                .ifPresent(whole -> handle(player, whole));
    }

    void forget(UUID player) {
        joining.remove(player);
    }

    void handle(ServerPlayer player, byte[] bytes) {
        // Compté avant d'être lu : lire coûte déjà.
        int limit = SpaceConfig.REQUESTS_PER_SECOND.get();
        int count = asked.merge(player.getUUID(), 1, Integer::sum);
        if (count > limit) {
            // Quelques « occupé », pour qu'un client pressé sache pourquoi ; au-delà, rien.
            if (count - limit <= limit && bytes.length >= Integer.BYTES) {
                reply(player, refused(ByteBuffer.wrap(bytes).getInt(), SpaceRefusedException.BUSY));
            }
            return;
        }
        ViewData.RequestData request;
        try {
            request = ViewCodec.request(bytes);
        } catch (UncheckedIOException e) {
            if (unreadable.pass(System.nanoTime() / 1_000_000)) {
                EriniumSpace.LOGGER.warn("Unreadable request from {}", player.getScoreboardName());
            }
            return;
        }
        if (request.to().isPresent()) {
            reply(player, travel(player, request, request.to().get()));
        } else if (listed.merge(player.getUUID(), 1, Integer::sum)
                > SpaceConfig.DESTINATION_LISTS_PER_SECOND.get()) {
            reply(player, refused(request.number(), SpaceRefusedException.BUSY));
        } else {
            reply(player, destinations(player, request));
        }
    }

    private void reply(ServerPlayer player, ViewData.ReplyData reply) {
        SpaceNetwork.sendReply(player, encode(reply));
    }

    private byte[] encode(ViewData.ReplyData reply) {
        return ViewCodec.encode(reply,
                law -> types.motions().type(law).map(MotionType::version).orElse(-1));
    }

    private static ViewData.ReplyData refused(int number, Id reason) {
        return new ViewData.ReplyData(number, Optional.of(reason), List.of());
    }

    /** Le véhicule, s'il est visible de ce joueur et qu'il peut le commander. */
    private Optional<Vessel> commanded(ServerPlayer player, Visibility.Sight sight, UUID id) {
        return space.vessels().get(id)
                .filter(vessel -> sight.sees(Ref.vessel(id)) && space.vessels().mayCommand(player, id));
    }

    private ViewData.ReplyData travel(ServerPlayer player, ViewData.RequestData request, Destination to) {
        Visibility.Sight sight = space.visibility().sight(player);
        UUID id = request.vessel();
        if (commanded(player, sight, id).isEmpty() || !sight.destination(to)
                || !space.vessels().mayTravel(player, id, to)) {
            return refused(request.number(), SpaceRefusedException.NOT_ALLOWED);
        }
        try {
            space.vessels().travel(id, to);
        } catch (SpaceRefusedException e) {
            return refused(request.number(), e.reason());
        } catch (IllegalArgumentException e) {
            return refused(request.number(), SpaceRefusedException.UNREACHABLE);
        }
        return new ViewData.ReplyData(request.number(), Optional.empty(), List.of());
    }

    private ViewData.ReplyData destinations(ServerPlayer player, ViewData.RequestData request) {
        Visibility.Sight sight = space.visibility().sight(player);
        Vessel vessel = commanded(player, sight, request.vessel()).orElse(null);
        if (vessel == null) {
            return refused(request.number(), SpaceRefusedException.NOT_ALLOWED);
        }
        SpaceContext context = space.places().context(space.simulation().clock().time());
        List<ViewData.DestinationData> entries = new ArrayList<>();
        for (DestinationType type : types.destinationTypes.all()) {
            for (Destination to : ModCalls.ask("destinations of " + type.id(), List.<Destination>of(),
                    () -> type.list(vessel))) {
                ViewData.DestinationData entry = entry(player, sight, context, vessel, to);
                if (entry != null) {
                    entries.add(entry);
                }
            }
        }
        return new ViewData.ReplyData(request.number(), Optional.empty(), entries);
    }

    /** {@code null} : ce lieu n'est pas à proposer à ce joueur. */
    private ViewData.DestinationData entry(ServerPlayer player, Visibility.Sight sight, SpaceContext context,
            Vessel vessel, Destination to) {
        DestinationType type = types.destinationTypes.get(to.type()).orElse(null);
        if (type == null || !sight.destination(to) || !space.vessels().mayTravel(player, vessel.id(), to)) {
            return null;
        }
        OptionalDouble duration;
        try {
            duration = space.vessels().estimate(vessel.id(), to);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (duration.isEmpty()) {
            return null;
        }
        Optional<Anchor> anchor = ModCalls.askOften("destination " + to.type(), Optional.empty(),
                () -> type.anchor(to.key(), context));
        return new ViewData.DestinationData(to,
                ModCalls.ask("name of " + to.type(), fr.eriniumgroup.space.core.Label.literal(to.key()),
                        () -> type.name(to.key())),
                anchor, duration.getAsDouble(), Convert.shown(to.type().toString(), ModCalls.ask(
                        "client data of " + to.type(), new CompoundTag(), () -> type.clientData(player, to.key()))));
    }
}
