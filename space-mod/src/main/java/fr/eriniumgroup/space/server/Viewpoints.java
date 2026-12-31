package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.transit.ViewpointService;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.universe.SpaceContext;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.VersionedTable;
import fr.eriniumgroup.space.core.view.ViewData;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * D'où chaque joueur regarde l'espace : ce qu'un mod a fixé, sinon le véhicule où il est, la région ancrée où il se
 * tient, l'astre dont il foule le sol. La dernière place connue est gardée pour les absents.
 */
final class Viewpoints implements ViewpointService {
    private final SpaceServer space;
    private final Map<UUID, ViewData.ViewpointData> chosen = new HashMap<>();
    private final VersionedTable last;

    Viewpoints(SpaceServer space) {
        this.space = space;
        this.last = new VersionedTable(space.simulation().store(), "viewpoints", 1, (key, value, from) -> value);
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    @Override
    public void set(ServerPlayer player, Pose pose) {
        onServerThread();
        chosen.put(player.getUUID(), ViewData.ViewpointData.at(Objects.requireNonNull(pose, "pose")));
    }

    @Override
    public void follow(ServerPlayer player, Ref ref) {
        onServerThread();
        chosen.put(player.getUUID(), ViewData.ViewpointData.following(Objects.requireNonNull(ref, "ref")));
    }

    @Override
    public void follow(ServerPlayer player, Anchor anchor) {
        onServerThread();
        Anchor known = new Anchor(anchor.around(),
                EriniumSpace.registrations().motions().current(anchor.motion()));
        chosen.put(player.getUUID(), ViewData.ViewpointData.following(known));
    }

    @Override
    public void clear(ServerPlayer player) {
        onServerThread();
        chosen.remove(player.getUUID());
    }

    @Override
    public Optional<Pose> positionOf(ServerLevel level, BlockPos pos) {
        onServerThread();
        return at(level, pos).flatMap(this::pose);
    }

    private Optional<ViewData.ViewpointData> at(ServerLevel level, BlockPos pos) {
        Optional<ViewData.ViewpointData> region = space.regions()
                .recordsAt(Convert.dimension(level), pos).stream().findFirst()
                .filter(here -> here.anchorIfAny().isPresent())
                .map(here -> ViewData.ViewpointData.following(Ref.region(here.id())));
        return region.or(() -> space.universe().universe()
                .bodyAt(Convert.dimension(level), pos.getX(), pos.getY(), pos.getZ())
                .map(body -> ViewData.ViewpointData.following(Ref.body(body.id()))));
    }

    private Optional<ViewData.ViewpointData> current(ServerPlayer player) {
        ViewData.ViewpointData fixed = chosen.get(player.getUUID());
        if (fixed != null) {
            return Optional.of(fixed);
        }
        Optional<ViewData.ViewpointData> vessel = space.vessels().vesselOf(player.getUUID())
                .map(boarded -> ViewData.ViewpointData.following(Ref.vessel(boarded.id())));
        return vessel.or(() -> at(player.serverLevel(), player.blockPosition()));
    }

    private Optional<Pose> pose(ViewData.ViewpointData view) {
        SpaceContext context = space.places().context(space.simulation().clock().time());
        if (view.follows().isPresent()) {
            return context.poseOf(view.follows().get());
        }
        return view.anchor().isPresent()
                ? Optional.ofNullable(EriniumSpace.registrations().motions().at(view.anchor().get(), context))
                : view.pose();
    }

    /** Où ce joueur est maintenant ; vide s'il n'est pas dans l'espace. */
    Optional<Pose> now(ServerPlayer player) {
        return current(player).flatMap(this::pose);
    }

    /** Vrai si la place choisie pour un joueur, même absent, tient à l'une de ces choses. */
    boolean following(Set<Ref> things) {
        return chosen.values().stream().anyMatch(view -> view.follows().filter(things::contains).isPresent()
                || view.anchor().filter(anchor -> things.contains(anchor.around())).isPresent());
    }

    /**
     * Ce qu'on envoie à ce joueur. Suivre une chose qui lui est cachée ne la lui fait pas connaître : il n'en reçoit
     * que la pose.
     */
    Optional<ViewData.ViewpointData> view(Visibility.Sight sight) {
        ServerPlayer player = sight.player();
        return current(player).flatMap(view -> view.follows().map(ref -> !sight.sees(ref))
                .or(() -> view.anchor().map(anchor -> !sight.anchor(anchor))).orElse(false)
                ? pose(view).map(ViewData.ViewpointData::at) : Optional.of(view));
    }

    @Override
    public Optional<Pose> lastPositionOf(UUID player) {
        onServerThread();
        ServerPlayer online = space.server().getPlayerList().getPlayer(player);
        if (online != null) {
            Optional<Pose> now = now(online);
            if (now.isPresent()) {
                return now;
            }
        }
        try {
            Optional<byte[]> saved = last.get(player.toString());
            return saved.isEmpty() ? Optional.empty() : Optional.of(Wire.read(saved.get(), Wire::pose));
        } catch (IOException | RuntimeException e) {
            EriniumSpace.LOGGER.error("Last viewpoint of {} is unreadable", player, e);
            return Optional.empty();
        }
    }

    /** Retient où ce joueur en est, au départ ou à l'arrêt. */
    void remember(ServerPlayer player) {
        now(player).ifPresent(pose -> last.put(player.getUUID().toString(),
                Wire.bytes(out -> Wire.pose(out, pose))));
    }
}
