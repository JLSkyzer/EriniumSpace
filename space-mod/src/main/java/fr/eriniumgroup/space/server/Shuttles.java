package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.legacy.bodies.Surface;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.simulation.SpaceSimulation;
import fr.eriniumgroup.space.core.sites.Site;
import fr.eriniumgroup.space.core.stations.Parcels;
import fr.eriniumgroup.space.core.stations.Station;
import fr.eriniumgroup.space.core.legacy.vessels.Destination;
import fr.eriniumgroup.space.core.legacy.vessels.Navigation;
import fr.eriniumgroup.space.core.legacy.vessels.Vessel;
import fr.eriniumgroup.space.core.legacy.vessels.VesselRegistry;
import fr.eriniumgroup.space.network.SpaceNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Les navettes dans le jeu : la cabine, le pas de tir, le sas, la carte et les voyages. Une navette reste où elle
 * est tant qu'on ne l'envoie pas ailleurs ; aucun rappel n'est instantané.
 */
@Temporary(until = "AxionEngine M14", reason = "cabine immobile, téléportée d'un lieu à l'autre, en attendant que les "
        + "véhicules volent avec AxionEngine")
public final class Shuttles {
    private static final int HALF = 3;
    private static final int HEIGHT = 4;
    private static final Id TYPE = new Id(EriniumSpace.ID, "shuttle");
    private static final Id DOCK = new Id(EriniumSpace.ID, "dock");
    private static final Id SITE = new Id(EriniumSpace.ID, "site");
    private static final String PARCEL = "Parcel";
    private static final UUID NOBODY = new UUID(0, 0);

    /** La navette, un véhicule comme les autres ; sa place dans la dimension spatiale est dans ses données. */
    static VesselType type() {
        return new VesselType() {
            @Override
            public Id id() {
                return TYPE;
            }

            @Override
            public void arrived(MinecraftServer server, fr.eriniumgroup.space.api.vessels.Vessel vessel) {
                SpaceServer.get().shuttles().arrived(vessel);
            }
        };
    }

    /** Les stations et les lieux du prototype, le temps qu'ils deviennent des régions. */
    static List<DestinationType> places() {
        return List.of(place(DOCK, key -> SpaceServer.get().stations().registry().get(UUID.fromString(key))
                .map(Station::anchor)), place(SITE, key -> SpaceServer.get().exploration().anchor(key)));
    }

    private static DestinationType place(Id id, Function<String, Optional<Anchor>> anchor) {
        return new DestinationType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public Optional<fr.eriniumgroup.space.core.motion.Anchor> anchor(String key, MotionContext context) {
                return SpaceServer.get() == null ? Optional.empty() : anchor.apply(key)
                        .filter(at -> Definitions.universe().body(at.body()).isPresent())
                        .map(at -> new fr.eriniumgroup.space.core.motion.Anchor(Ref.body(at.body()),
                                Motion.kepler(at.orbit())));
            }

            @Override
            public Label name(String key) {
                return Label.translatable("destination.eriniumspace." + id.path());
            }
        };
    }

    private static fr.eriniumgroup.space.core.vessels.Destination current(Destination destination) {
        if (destination instanceof Destination.Orbit orbit) {
            return fr.eriniumgroup.space.core.vessels.Destination.orbit(orbit.body());
        }
        if (destination instanceof Destination.Dock dock) {
            return new fr.eriniumgroup.space.core.vessels.Destination(DOCK, dock.station().toString());
        }
        return new fr.eriniumgroup.space.core.vessels.Destination(SITE, ((Destination.Site) destination).key());
    }

    private static Optional<Destination> former(fr.eriniumgroup.space.core.vessels.Destination destination) {
        if (destination.type().equals(fr.eriniumgroup.space.core.vessels.Destination.ORBIT)) {
            return Optional.of(new Destination.Orbit(Id.parse(destination.key())));
        }
        if (destination.type().equals(DOCK)) {
            return Optional.of(new Destination.Dock(UUID.fromString(destination.key())));
        }
        return destination.type().equals(SITE) ? Optional.of(new Destination.Site(destination.key()))
                : Optional.empty();
    }

    /** La navette telle que le reste du prototype et le client la connaissent. */
    private Vessel view(fr.eriniumgroup.space.api.vessels.Vessel vessel) {
        UUID owner = vessel.owner().filter(o -> o.provider().equals(Owner.PLAYER))
                .map(o -> UUID.fromString(o.key())).orElse(NOBODY);
        VesselState state = vessel.state();
        Destination at = null;
        Vessel.Voyage voyage = null;
        if (state instanceof VesselState.Parked parked) {
            at = former(parked.at()).orElse(null);
        } else if (state instanceof VesselState.Travelling leg) {
            Destination to = former(leg.to()).orElse(null);
            at = leg.from().flatMap(Shuttles::former).orElse(to);
            if (to != null) {
                SpacePos end = places.context(leg.arrival()).poseOf(leg.to()).map(Shuttles::flat)
                        .orElseGet(() -> flat(leg.start()));
                voyage = new Vessel.Voyage(to, leg.departure(), leg.arrival(), flat(leg.start()), end);
            }
        }
        return new Vessel(vessel.id(), owner, vessel.name().fallback(), vessel.data().getInt(PARCEL), at, voyage);
    }

    private static SpacePos flat(Pose pose) {
        return new SpacePos(pose.position().x(), pose.position().y(), pose.position().z());
    }

    private final MinecraftServer server;
    private final SpaceSimulation simulation;
    private final Stations stations;
    /** Une parcelle qu'aucune région n'occupe. */
    private final ToIntFunction<Transaction> reserveParcel;
    private final Consumer<ServerPlayer> viewChanged;
    private final Exploration exploration;
    private final VesselServiceImpl vessels;
    private final Places places;
    private final Transits transits;

    Shuttles(MinecraftServer server, SpaceSimulation simulation, Stations stations, Exploration exploration,
            VesselServiceImpl vessels, Places places, Transits transits, Consumer<ServerPlayer> viewChanged,
            ToIntFunction<Transaction> reserveParcel) {
        this.reserveParcel = reserveParcel;
        this.exploration = exploration;
        this.server = server;
        this.simulation = simulation;
        this.stations = stations;
        this.vessels = vessels;
        this.places = places;
        this.transits = transits;
        this.viewChanged = viewChanged;
        // Les places déjà prises ne seront pas redonnées.
        all().forEach(vessel -> simulation.parcels().used(vessel.parcel()));
    }

    private Stream<Vessel> all() {
        return vessels.all().stream().filter(vessel -> vessel.type().equals(TYPE)).map(this::view);
    }

    /** La première navette de ce joueur : le prototype ne lui en donne qu'une. */
    public Optional<Vessel> ownedBy(UUID player) {
        return vessels.ownedBy(Owner.player(player)).stream().filter(vessel -> vessel.type().equals(TYPE))
                .findFirst().map(this::view);
    }

    /** Vrai tant que ce joueur est pris dans un passage. */
    public boolean inTransit(UUID player) {
        return transits.pending(player);
    }

    /** La navette dont la cabine occupe cette parcelle. */
    Optional<Vessel> at(int parcel) {
        return all().filter(vessel -> vessel.parcel() == parcel).findFirst();
    }

    /** Vrai si une navette est à ce lieu ou s'y rend. */
    boolean headsTo(Destination destination) {
        return all().anyMatch(vessel -> destination.equals(vessel.at())
                || vessel.travelling() && vessel.voyage().to().equals(destination));
    }

    private Vessel refreshed(Vessel vessel) {
        return view(vessels.get(vessel.id()).orElseThrow());
    }

    public Navigation navigation() {
        return new Navigation(Definitions.universe(), stations.registry()::get, exploration::anchor,
                SpaceConfig.DEFAULT_SPEED.get(), SpaceConfig.MINIMUM_VOYAGE_SECONDS.get());
    }

    private double time() {
        return simulation.clock().time();
    }

    /** La navette dont la cabine occupe la parcelle où se tient le joueur. */
    public Optional<Vessel> boarded(ServerPlayer player) {
        if (player.level().dimension() != SpaceDimension.KEY) {
            return Optional.empty();
        }
        return at(Parcels.indexAt(player.getBlockX(), player.getBlockZ()));
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable("message.eriniumspace." + key, args), false);
    }

    private static String duration(double seconds) {
        long total = Math.max(1, Math.round(seconds));
        return total < 60 ? total + " s" : total / 60 + " min " + total % 60 + " s";
    }

    /** La durée restante en secondes réelles, à la vitesse actuelle de l'horloge. */
    private Component remaining(Vessel.Voyage voyage) {
        double rate = simulation.clock().rate();
        return rate == 0 ? Component.translatable("message.eriniumspace.time_frozen")
                : Component.literal(duration((voyage.arrival() - time()) / rate));
    }

    public Component name(Destination destination) {
        if (destination instanceof Destination.Orbit orbit) {
            String body = Definitions.universe().body(orbit.body()).map(Body::name)
                    .orElseGet(() -> orbit.body().toString());
            return Component.translatable("destination.eriniumspace.orbit", body);
        }
        if (destination instanceof Destination.Site site) {
            return exploration.name(site.key());
        }
        return stations.registry().get(((Destination.Dock) destination).station())
                .<Component>map(station -> Component.literal(station.name()))
                .orElseGet(() -> Component.translatable("destination.eriniumspace.lost"));
    }

    private Destination home() {
        Body home = Definitions.universe().bodyByDimension(Definitions.OVERWORLD)
                .or(() -> Definitions.universe().bodies().stream().filter(b -> b.type() != BodyType.STAR).findFirst())
                .orElseThrow(() -> new IllegalArgumentException("the universe has no planet"));
        return new Destination.Orbit(home.id());
    }

    /** Un lieu qui n'existe plus (station supprimée, astre retiré d'un pack) renvoie la navette chez elle. */
    private Vessel repaired(Vessel vessel) {
        if (!vessel.travelling() && (vessel.at() == null || navigation().anchor(vessel.at()).isEmpty())) {
            vessels.park(vessel.id(), current(home()));
            return refreshed(vessel);
        }
        return vessel;
    }

    private Vessel vesselFor(ServerPlayer player, Destination where) {
        Optional<Vessel> known = ownedBy(player.getUUID());
        if (known.isPresent()) {
            return repaired(known.get());
        }
        Transaction transaction = new Transaction();
        CompoundTag data = new CompoundTag();
        data.putInt(PARCEL, reserveParcel.applyAsInt(transaction));
        fr.eriniumgroup.space.api.vessels.Vessel created = vessels.request(TYPE)
                .owner(Owner.player(player.getUUID()))
                .name(Label.literal(player.getGameProfile().getName() + "'s shuttle"))
                .at(current(where)).data(data).create();
        simulation.store().commit(transaction);
        simulation.parcels().used(data.getInt(PARCEL));
        return view(created);
    }

    /** Une demande du joueur qu'un mod ou une limite refuse : il le sait, rien d'autre ne change. */
    private void unlessRefused(ServerPlayer player, Runnable action) {
        try {
            action.run();
        } catch (SpaceRefusedException e) {
            tell(player, "shuttle.refused");
            EriniumSpace.LOGGER.info("Shuttle request of {} refused: {}", player.getGameProfile().getName(),
                    e.getMessage());
        }
    }

    // Pas de tir

    public void padUsed(ServerPlayer player, ServerLevel level, BlockPos pos) {
        padUsed(player, level, pos, SpaceNetwork.reaches(player));
    }

    /** {@code entry} : masquer le changement de monde par l'entrée d'atmosphère plutôt que téléporter aussitôt. */
    public void padUsed(ServerPlayer player, ServerLevel level, BlockPos pos, boolean entry) {
        if (transits.pending(player.getUUID())) {
            return;
        }
        unlessRefused(player, () -> usePad(player, level, pos, entry));
    }

    private void usePad(ServerPlayer player, ServerLevel level, BlockPos pos, boolean entry) {
        Destination here;
        if (level.dimension() == SpaceDimension.KEY) {
            int parcel = Parcels.indexAt(pos.getX(), pos.getZ());
            // Le pont d'observation n'est nulle part : son pas de tir ramène chez soi.
            if (parcel == 0) {
                goHome(player);
                return;
            }
            Station station = stations.registry().atParcel(parcel).orElse(null);
            Site site = exploration.sites().atParcel(parcel).orElse(null);
            if (site != null) {
                here = new Destination.Site(site.key());
            } else if (station != null && station.mayVisit(player.getUUID())) {
                here = new Destination.Dock(station.id());
            } else {
                tell(player, "pad.nowhere");
                return;
            }
        } else {
            Body body = Definitions.universe().bodyByDimension(Convert.dimension(level)).orElse(null);
            if (body == null) {
                tell(player, "pad.unreachable");
                return;
            }
            here = new Destination.Orbit(body.id());
        }
        Vessel vessel = vesselFor(player, here);
        if (vessel.travelling()) {
            tell(player, "shuttle.yours_in_flight", name(vessel.voyage().to()), remaining(vessel.voyage()));
        } else if (vessel.at().equals(here)) {
            board(player, level, pos, vessel, entry);
        } else {
            tell(player, "shuttle.called", remaining(depart(vessel, here)));
        }
    }

    /** Ceux qui se tiennent sur le pas de tir avec le propriétaire partent avec lui, et eux seuls. */
    private void board(ServerPlayer owner, ServerLevel from, BlockPos pad, Vessel vessel, boolean entry) {
        ServerLevel space = server.getLevel(SpaceDimension.KEY);
        if (space == null) {
            tell(owner, "shuttle.no_space");
            return;
        }
        List<ServerPlayer> party = new ArrayList<>(from.players().stream()
                .filter(p -> p != owner && !p.isSpectator() && p.blockPosition().equals(pad)).toList());
        party.add(0, owner);
        // Le départ d'un astre masque le changement de monde ; chez soi on embarque sur-le-champ.
        if (entry && from.dimension() != Level.OVERWORLD) {
            passage(owner, party, space, Stations.dock(vessel.parcel()),
                    p -> stillBoarding(p, owner.getUUID(), from, pad, vessel),
                    passengers -> takeAboard(passengers, space, from, pad, vessel));
        } else {
            takeAboard(party, space, from, pad, vessel);
        }
    }

    /** Un passage masqué par l'entrée d'atmosphère ; s'il est abandonné, le joueur qui l'a demandé est prévenu. */
    private void passage(ServerPlayer asker, List<ServerPlayer> party, ServerLevel to, BlockPos at,
            Predicate<ServerPlayer> valid, Consumer<List<ServerPlayer>> move) {
        transits.request(to, at).passengers(party).preload(2)
                .effect(SpaceNetwork.ATMOSPHERE_VEIL, new CompoundTag())
                .validIf(entity -> entity instanceof ServerPlayer p && p.isAlive() && valid.test(p))
                .mover(moved -> move.accept(moved.stream().map(ServerPlayer.class::cast).toList()))
                .start().thenAccept(moved -> {
                    if (moved.isEmpty() && server.getPlayerList().getPlayer(asker.getUUID()) != null) {
                        tell(server.getPlayerList().getPlayer(asker.getUUID()), "shuttle.entry_aborted");
                    }
                });
    }

    private boolean stillBoarding(ServerPlayer player, UUID owner, ServerLevel from, BlockPos pad, Vessel vessel) {
        Vessel now = ownedBy(owner).orElse(null);
        if (now == null || !now.id().equals(vessel.id()) || now.travelling() || !vessel.at().equals(now.at())
                || !from.getBlockState(pad).is(SpaceContent.LAUNCH_PAD.get())) {
            return false;
        }
        return player.getUUID().equals(owner) ? player.blockPosition().closerThan(pad, 8)
                : player.blockPosition().equals(pad);
    }

    private void takeAboard(List<ServerPlayer> party, ServerLevel space, ServerLevel from, BlockPos pad,
            Vessel vessel) {
        buildCabin(space, vessel.parcel());
        for (ServerPlayer player : party) {
            // Seul un départ de l'Overworld dit où y revenir.
            if (from.dimension() == Level.OVERWORLD) {
                pads().setReturnPad(player.getUUID(), new VesselRegistry.Pad(Convert.dimension(from),
                        pad.getX(), pad.getY(), pad.getZ()));
            }
            player.setYRot(180);
            player.setXRot(0);
            stations.arrive(player, space, vessel.parcel());
            viewChanged.accept(player);
        }
    }

    // Cabine

    private void buildCabin(ServerLevel level, int parcel) {
        BlockPos floor = Stations.dock(parcel);
        level.getChunkAt(floor);
        BlockPos console = floor.offset(0, 1, 1 - HALF);
        if (level.getBlockState(console).is(SpaceContent.NAV_CONSOLE.get())) {
            return;
        }
        BlockState hull = Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState();
        BlockState glass = Blocks.GLASS.defaultBlockState();
        for (int x = -HALF; x <= HALF; x++) {
            for (int y = 0; y <= HEIGHT; y++) {
                for (int z = -HALF; z <= HALF; z++) {
                    boolean wall = Math.abs(x) == HALF || Math.abs(z) == HALF;
                    BlockState state = Blocks.AIR.defaultBlockState();
                    if (y == 0) {
                        // Plancher vitré au centre : un astre sous la navette reste visible.
                        state = wall ? hull : Math.abs(x) <= 1 && Math.abs(z) <= 1 ? glass
                                : Blocks.SMOOTH_STONE.defaultBlockState();
                    } else if (y == HEIGHT) {
                        state = Math.abs(x) <= 1 && Math.abs(z) <= 1 ? glass
                                : Math.abs(x) == 2 && Math.abs(z) == 2 ? Blocks.SEA_LANTERN.defaultBlockState() : hull;
                    } else if (wall) {
                        boolean window = y >= 2 && Math.min(Math.abs(x), Math.abs(z)) <= 1;
                        state = window ? glass : hull;
                    }
                    level.setBlock(floor.offset(x, y, z), state, 2);
                }
            }
        }
        level.setBlock(console, SpaceContent.NAV_CONSOLE.get().defaultBlockState()
                .setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH), 2);
        for (int y = 1; y <= 2; y++) {
            level.setBlock(floor.offset(0, y, HALF), SpaceContent.AIRLOCK.get().defaultBlockState(), 2);
        }
    }

    static boolean insideCabin(int parcel, BlockPos pos) {
        BlockPos floor = Stations.dock(parcel);
        return Math.abs(pos.getX() - floor.getX()) <= HALF && Math.abs(pos.getZ() - floor.getZ()) <= HALF
                && pos.getY() >= floor.getY() && pos.getY() <= floor.getY() + HEIGHT;
    }

    // Sas

    public void airlockUsed(ServerPlayer player) {
        airlockUsed(player, SpaceNetwork.reaches(player));
    }

    public void airlockUsed(ServerPlayer player, boolean entry) {
        if (transits.pending(player.getUUID())) {
            return;
        }
        Vessel vessel = boarded(player).map(this::repaired).orElse(null);
        if (vessel == null) {
            return;
        }
        if (vessel.travelling()) {
            tell(player, "shuttle.in_flight", name(vessel.voyage().to()), remaining(vessel.voyage()));
            return;
        }
        if (vessel.at() instanceof Destination.Dock dock) {
            Station station = stations.registry().get(dock.station()).orElse(null);
            if (station == null || !station.mayVisit(player.getUUID())) {
                refused(player, vessel, "station.no_access");
                return;
            }
            stations.sendTo(player, station);
            viewChanged.accept(player);
            return;
        }
        if (vessel.at() instanceof Destination.Site site) {
            disembark(player, vessel, site.key());
            return;
        }
        Body body = Definitions.universe().body(((Destination.Orbit) vessel.at()).body()).orElseThrow();
        if (body.surface() == null) {
            refused(player, vessel, "shuttle.no_surface", body.name());
        } else if (body.surface().dimension().equals(Definitions.OVERWORLD)) {
            goHome(player);
        } else {
            land(player, vessel, body.surface(), entry);
        }
    }

    /** Un passager ne pilote pas : quand le sas ne mène nulle part, il le ramène chez lui. */
    private void refused(ServerPlayer player, Vessel vessel, String key, Object... args) {
        tell(player, key, args);
        if (!vessel.owner().equals(player.getUUID())) {
            goHome(player);
        }
    }

    /** Renvoie chez lui qui n'a plus le droit d'être où il est. */
    void evict(ServerPlayer player) {
        tell(player, "station.no_access");
        goHome(player);
    }

    private void disembark(ServerPlayer player, Vessel vessel, String key) {
        ServerLevel space = server.getLevel(SpaceDimension.KEY);
        BlockPos pad = space == null ? null : exploration.open(space, key).orElse(null);
        if (pad == null) {
            refused(player, vessel, "site.gone");
            return;
        }
        stations.enter(player, Parcels.indexAt(pad.getX(), pad.getZ()));
        stepOnto(player, space, pad);
        viewChanged.accept(player);
    }

    private ServerLevel level(Id dimension) {
        return Convert.level(server, dimension);
    }

    /** Les pas de tir de retour, gardés par le registre du prototype. */
    private VesselRegistry pads() {
        return simulation.vessels();
    }

    private void land(ServerPlayer player, Vessel vessel, Surface surface, boolean entry) {
        ServerLevel level = level(surface.dimension());
        if (level == null) {
            refused(player, vessel, "shuttle.no_dimension", surface.dimension().toString());
            return;
        }
        if (!entry) {
            stepOnto(player, level, landingPad(level, surface));
            return;
        }
        // Encore à bord de la même navette, restée au même endroit.
        passage(player, List.of(player), level, new BlockPos(surface.landingX(), 0, surface.landingZ()),
                p -> boarded(p).filter(v -> v.id().equals(vessel.id()) && !v.travelling()
                        && vessel.at().equals(v.at())).isPresent(),
                passengers -> passengers.forEach(p -> stepOnto(p, level, landingPad(level, surface))));
    }

    /** Le pas de tir du point d'atterrissage, construit sur le sol s'il manque. */
    public BlockPos landingPad(ServerLevel level, Surface surface) {
        int x = surface.landingX();
        int z = surface.landingZ();
        level.getChunk(x >> 4, z >> 4);
        BlockPos known = LandingSite.of(level);
        if (known != null) {
            BlockPos restored = Arrival.restorePad(level, known);
            if (!restored.equals(known)) {
                LandingSite.set(level, restored);
            }
            return restored;
        }
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        if (ground < level.getMinBuildHeight()) {
            ground = surface.landingY();
        }
        BlockPos pad = new BlockPos(x, ground + 1, z);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlockAndUpdate(pad.offset(dx, -1, dz), Blocks.SMOOTH_STONE.defaultBlockState());
                for (int dy = 0; dy <= 3; dy++) {
                    level.setBlockAndUpdate(pad.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
        level.setBlockAndUpdate(pad, SpaceContent.LAUNCH_PAD.get().defaultBlockState());
        LandingSite.set(level, pad);
        return pad;
    }

    private static void stepOnto(ServerPlayer player, ServerLevel level, BlockPos pad) {
        Vec3 at = Arrival.byPad(level, pad);
        player.teleportTo(level, at.x, at.y, at.z, 90, 0);
        player.resetFallDistance();
    }

    /** Au pas de tir du dernier départ s'il existe encore, sinon au point de réapparition. */
    private void goHome(ServerPlayer player) {
        VesselRegistry.Pad pad = pads().returnPad(player.getUUID()).orElse(null);
        if (pad != null) {
            ServerLevel level = level(pad.dimension());
            BlockPos pos = new BlockPos(pad.x(), pad.y(), pad.z());
            if (level != null) {
                level.getChunkAt(pos);
                if (level.getBlockState(pos).is(SpaceContent.LAUNCH_PAD.get())) {
                    stepOnto(player, level, pos);
                    return;
                }
            }
        }
        // Un lit dans l'espace ne compte pas : on rentre sur une planète.
        BlockPos bed = player.getRespawnPosition();
        ServerLevel level = player.getRespawnDimension() == SpaceDimension.KEY ? null
                : server.getLevel(player.getRespawnDimension());
        Vec3 at = level == null || bed == null ? null : Player
                .findRespawnPositionAndUseSpawnBlock(level, bed, player.getRespawnAngle(), player.isRespawnForced(), true)
                .orElse(null);
        if (at == null) {
            level = server.overworld();
            BlockPos spawn = level.getSharedSpawnPos();
            level.getChunkAt(spawn);
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn);
            at = Arrival.near(level, top, top, Vec3.atBottomCenterOf(top));
        }
        player.teleportTo(level, at.x, at.y, at.z, 0, 0);
        player.resetFallDistance();
    }

    // Carte et voyages

    private SpacePos position(Vessel vessel) {
        return navigation().position(vessel, time()).orElse(SpacePos.ORIGIN);
    }

    public void consoleUsed(ServerPlayer player) {
        Vessel vessel = boarded(player).map(this::repaired).orElse(null);
        if (vessel == null) {
            return;
        }
        if (vessel.travelling()) {
            tell(player, "shuttle.in_flight", name(vessel.voyage().to()), remaining(vessel.voyage()));
            return;
        }
        if (!vessel.owner().equals(player.getUUID())) {
            tell(player, "shuttle.not_owner");
            return;
        }
        SpaceNetwork.openMap(player, map(player, vessel), exploration.zones().stream()
                .map(zone -> new SpaceNetwork.MapZone(zone.name(), zone.around().toString())).toList());
    }

    /** Ce que la carte propose à ce joueur depuis sa navette, avec la durée réelle de chaque trajet. */
    public List<SpaceNetwork.MapEntry> map(ServerPlayer player, Vessel vessel) {
        Navigation navigation = navigation();
        SpacePos from = position(vessel);
        List<Destination> targets = new ArrayList<>();
        Definitions.universe().bodies().forEach(body -> targets.add(new Destination.Orbit(body.id())));
        stations.registry().visibleTo(player.getUUID()).stream().limit(100)
                .forEach(station -> targets.add(new Destination.Dock(station.id())));
        targets.addAll(exploration.listed(from));
        if (!targets.contains(vessel.at())) {
            targets.add(vessel.at());
        }
        List<SpaceNetwork.MapEntry> entries = new ArrayList<>();
        double rate = simulation.clock().rate();
        for (Destination target : targets) {
            if (navigation.anchor(target).isEmpty()) {
                continue;
            }
            boolean here = target.equals(vessel.at());
            int seconds = here || rate == 0 ? 0
                    : (int) Math.round(vessels.estimate(vessel.id(), current(target)).orElse(0.0) / rate);
            entries.add(new SpaceNetwork.MapEntry(target, name(target), seconds, here));
        }
        return entries;
    }

    /** Demande venue de la carte : tout est revérifié ici. */
    public void travel(ServerPlayer player, Destination target) {
        unlessRefused(player, () -> {
            Vessel vessel = boarded(player).map(this::repaired).orElse(null);
            if (vessel == null || !vessel.owner().equals(player.getUUID()) || vessel.travelling()
                    || target.equals(vessel.at()) || !insideCabin(vessel.parcel(), player.blockPosition())) {
                return;
            }
            if (target instanceof Destination.Dock dock && stations.registry().get(dock.station())
                    .map(station -> !station.mayVisit(player.getUUID())).orElse(true)) {
                return;
            }
            if (navigation().anchor(target).isEmpty()) {
                return;
            }
            Vessel.Voyage voyage = depart(vessel, target);
            aboard(vessel).forEach(p -> tell(p, "shuttle.course", name(target), remaining(voyage)));
        });
    }

    private Vessel.Voyage depart(Vessel vessel, Destination target) {
        vessels.travel(vessel.id(), current(target));
        aboard(vessel).forEach(viewChanged);
        return refreshed(vessel).voyage();
    }

    private List<ServerPlayer> aboard(Vessel vessel) {
        ServerLevel space = server.getLevel(SpaceDimension.KEY);
        return space == null ? List.of() : space.players().stream()
                .filter(p -> Parcels.indexAt(p.getBlockX(), p.getBlockZ()) == vessel.parcel()).toList();
    }

    /** Prévient les occupants et le propriétaire d'une navette arrivée. */
    void arrived(fr.eriniumgroup.space.api.vessels.Vessel arrived) {
        Vessel here = repaired(view(arrived));
        List<ServerPlayer> told = new ArrayList<>(aboard(here));
        ServerPlayer owner = server.getPlayerList().getPlayer(here.owner());
        if (owner != null && !told.contains(owner)) {
            told.add(owner);
        }
        told.forEach(player -> tell(player, "shuttle.arrived", name(here.at())));
        aboard(here).forEach(viewChanged);
    }

    /** Une destination disparue en route laisse le véhicule libre : une navette rentre alors chez elle. */
    void tick() {
        all().filter(vessel -> !vessel.travelling() && vessel.at() == null).toList()
                .forEach(vessel -> arrived(vessels.get(vessel.id()).orElseThrow()));
    }

    /** Fonde une station autour de l'astre que survole la navette, qui s'y amarre. */
    public Station foundStation(ServerPlayer player, String wanted) {
        Vessel vessel = boarded(player).map(this::repaired).orElse(null);
        if (vessel == null || !vessel.owner().equals(player.getUUID())) {
            throw new IllegalArgumentException("message.eriniumspace.core.aboard");
        }
        if (vessel.travelling() || !(vessel.at() instanceof Destination.Orbit)) {
            throw new IllegalArgumentException("message.eriniumspace.core.orbit");
        }
        Anchor anchor = navigation().anchor(vessel.at()).orElseThrow();
        String name = wanted != null ? wanted : player.getGameProfile().getName() + " "
                + (stations.registry().all().stream().filter(s -> s.owner().equals(player.getUUID())).count() + 1);
        Station station = stations.create(player.getUUID(), name, anchor);
        vessels.park(vessel.id(), current(new Destination.Dock(station.id())));
        aboard(vessel).forEach(viewChanged);
        tell(player, "station.founded", station.name());
        return station;
    }
}
